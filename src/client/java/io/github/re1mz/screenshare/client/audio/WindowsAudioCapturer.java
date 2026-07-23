package io.github.re1mz.screenshare.client.audio;

import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Guid;
import com.sun.jna.platform.win32.Ole32;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.platform.win32.COM.Unknown;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import org.jetbrains.annotations.Nullable;

/**
 * Captures the speaker output on Windows through WASAPI loopback.
 *
 * <p>WASAPI is a COM API, and JNA has no ready-made bindings for it, so the interfaces are
 * driven by hand: each object is a pointer, and each method is a call into its vtable at a
 * fixed index. The indices below come straight from the Windows headers and never change.
 *
 * <p>Loopback works on any Windows machine with no setup, which is why it is worth the plumbing:
 * unlike a "Stereo Mix" recording device, the player does not have to enable anything.
 */
public class WindowsAudioCapturer implements AudioCapturer {

	// COM class and interface identifiers, from mmdeviceapi.h and audioclient.h.
	private static final Guid.GUID CLSID_MMDeviceEnumerator = Guid.GUID.fromString("{BCDE0395-E52F-467C-8E3D-C4579291692E}");
	private static final Guid.GUID IID_IMMDeviceEnumerator = Guid.GUID.fromString("{A95664D2-9614-4F35-A746-DE8DB63617E6}");
	private static final Guid.GUID IID_IAudioClient = Guid.GUID.fromString("{1CB9AD4C-DBFA-4C32-B178-C2F568A703B2}");
	private static final Guid.GUID IID_IAudioCaptureClient = Guid.GUID.fromString("{C8ADBD64-E71E-48A0-A4DE-185C395CD317}");

	// vtable method indices. IUnknown occupies 0..2 on every interface.
	private static final int MM_GET_DEFAULT_ENDPOINT = 4;
	private static final int DEVICE_ACTIVATE = 3;
	private static final int CLIENT_INITIALIZE = 3;
	private static final int CLIENT_GET_MIX_FORMAT = 8;
	private static final int CLIENT_START = 10;
	private static final int CLIENT_STOP = 11;
	private static final int CLIENT_GET_SERVICE = 14;
	private static final int CAPTURE_GET_BUFFER = 3;
	private static final int CAPTURE_RELEASE_BUFFER = 4;
	private static final int CAPTURE_GET_NEXT_PACKET = 5;

	private static final int CLSCTX_ALL = 23;
	private static final int E_RENDER = 0;
	private static final int E_CONSOLE = 0;
	private static final int SHARE_MODE_SHARED = 0;
	private static final int STREAMFLAGS_LOOPBACK = 0x00020000;
	/** 1 second of buffer, in 100-nanosecond units. */
	private static final long BUFFER_DURATION = 10_000_000L;
	private static final int WAVE_FORMAT_IEEE_FLOAT = 0x0003;
	private static final int WAVE_FORMAT_EXTENSIBLE = 0xFFFE;

	@Nullable
	private Call enumerator;
	@Nullable
	private Call device;
	@Nullable
	private Call client;
	@Nullable
	private Call capture;
	@Nullable
	private Pointer mixFormat;

	private int sampleRate;
	private int channels;
	private int bitsPerSample;
	private boolean floatSamples;
	private boolean initialised;

	/** A COM interface pointer whose vtable methods can be called by index. */
	private static final class Call extends Unknown {
		private final Pointer self;

		Call(Pointer pointer) {
			super(pointer);
			this.self = pointer;
		}

		int hresult(int index, Object... rest) {
			Object[] args = new Object[rest.length + 1];
			args[0] = self;
			System.arraycopy(rest, 0, args, 1, rest.length);
			return _invokeNativeInt(index, args);
		}
	}

	@Override
	public boolean isSupported() {
		return true;
	}

	@Override
	public int sampleRate() {
		return sampleRate;
	}

	@Override
	public int channels() {
		return channels;
	}

	@Override
	public void start() throws AudioException {
		Ole32.INSTANCE.CoInitializeEx(Pointer.NULL, 0);

		enumerator = create(CLSID_MMDeviceEnumerator, IID_IMMDeviceEnumerator);

		// The default playback device, opened for loopback rather than a microphone.
		PointerByReference devicePtr = new PointerByReference();
		check(enumerator.hresult(MM_GET_DEFAULT_ENDPOINT, E_RENDER, E_CONSOLE, devicePtr), "get default device");
		device = new Call(devicePtr.getValue());

		PointerByReference clientPtr = new PointerByReference();
		check(device.hresult(DEVICE_ACTIVATE, IID_IAudioClient, CLSCTX_ALL, Pointer.NULL, clientPtr), "activate client");
		client = new Call(clientPtr.getValue());

		PointerByReference formatPtr = new PointerByReference();
		check(client.hresult(CLIENT_GET_MIX_FORMAT, formatPtr), "get mix format");
		mixFormat = formatPtr.getValue();
		readFormat(mixFormat);

		check(client.hresult(CLIENT_INITIALIZE,
				SHARE_MODE_SHARED, STREAMFLAGS_LOOPBACK, BUFFER_DURATION, 0L, mixFormat, Pointer.NULL), "initialize");

		PointerByReference capturePtr = new PointerByReference();
		check(client.hresult(CLIENT_GET_SERVICE, IID_IAudioCaptureClient, capturePtr), "get capture service");
		capture = new Call(capturePtr.getValue());

		check(client.hresult(CLIENT_START), "start");
		initialised = true;
	}

	@Nullable
	@Override
	public float[] read() throws AudioException {
		Call captureClient = capture;
		if (captureClient == null) {
			return null;
		}

		IntByReference packetFrames = new IntByReference();
		check(captureClient.hresult(CAPTURE_GET_NEXT_PACKET, packetFrames), "next packet size");
		int frames = packetFrames.getValue();
		if (frames == 0) {
			return null;
		}

		PointerByReference data = new PointerByReference();
		IntByReference framesAvailable = new IntByReference();
		IntByReference flags = new IntByReference();
		check(captureClient.hresult(CAPTURE_GET_BUFFER, data, framesAvailable, flags, Pointer.NULL, Pointer.NULL),
				"get buffer");

		int available = framesAvailable.getValue();
		float[] samples = new float[available * channels];

		// Bit 1 (AUDCLNT_BUFFERFLAGS_SILENT) means the packet is silence and the data pointer may
		// be null; the samples array is already zeroed, so just skip the read.
		boolean silent = (flags.getValue() & 0x2) != 0;
		if (!silent && data.getValue() != null) {
			readSamples(data.getValue(), samples, available);
		}

		captureClient.hresult(CAPTURE_RELEASE_BUFFER, available);
		return samples;
	}

	private void readSamples(Pointer buffer, float[] out, int frames) {
		int total = frames * channels;
		if (floatSamples) {
			for (int i = 0; i < total; i++) {
				out[i] = buffer.getFloat((long) i * Float.BYTES);
			}
		} else if (bitsPerSample == 16) {
			for (int i = 0; i < total; i++) {
				out[i] = buffer.getShort((long) i * Short.BYTES) / 32768f;
			}
		} else {
			// An unexpected sample size: leave silence rather than misread it as noise.
			java.util.Arrays.fill(out, 0f);
		}
	}

	/** Reads the parts of WAVEFORMATEX we need straight out of the returned struct. */
	private void readFormat(Pointer format) {
		int formatTag = format.getShort(0) & 0xFFFF;
		channels = format.getShort(2) & 0xFFFF;
		sampleRate = format.getInt(4);
		bitsPerSample = format.getShort(14) & 0xFFFF;

		if (formatTag == WAVE_FORMAT_EXTENSIBLE) {
			// The real format tag hides in the extension; the mix format is float in practice.
			floatSamples = bitsPerSample == 32;
		} else {
			floatSamples = formatTag == WAVE_FORMAT_IEEE_FLOAT;
		}
	}

	private static Call create(Guid.GUID clsid, Guid.GUID iid) throws AudioException {
		PointerByReference ref = new PointerByReference();
		WinNT.HRESULT result = Ole32.INSTANCE.CoCreateInstance(clsid, Pointer.NULL, CLSCTX_ALL, iid, ref);
		if (result.intValue() != 0) {
			throw new AudioException("Could not create audio device enumerator (0x" + Integer.toHexString(result.intValue()) + ")");
		}
		return new Call(ref.getValue());
	}

	private static void check(int hresult, String what) throws AudioException {
		if (hresult != 0) {
			throw new AudioException("WASAPI " + what + " failed (0x" + Integer.toHexString(hresult) + ")");
		}
	}

	@Override
	public void stop() {
		if (client != null && initialised) {
			client.hresult(CLIENT_STOP);
		}
		initialised = false;
	}

	@Override
	public void close() {
		stop();
		release(capture);
		release(client);
		release(device);
		release(enumerator);
		capture = null;
		client = null;
		device = null;
		enumerator = null;
		if (mixFormat != null) {
			Ole32.INSTANCE.CoTaskMemFree(mixFormat);
			mixFormat = null;
		}
	}

	private static void release(@Nullable Call call) {
		if (call != null) {
			call.Release();
		}
	}
}

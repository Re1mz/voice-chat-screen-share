package io.github.re1mz.screenshare.client.audio;

import com.sun.jna.Callback;
import com.sun.jna.CallbackReference;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.platform.win32.Guid;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.Ole32;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.platform.win32.COM.Unknown;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.Nullable;

/**
 * Captures the speaker output on Windows <em>except</em> the sound Minecraft itself makes.
 *
 * <p>Plain loopback records the final mix, which includes voice chat playing back through the
 * game — so a streamer's own broadcast would carry the voices of the people watching, and they
 * would hear themselves. Windows can capture everything a chosen process tree does <em>not</em>
 * produce, so this asks it to capture all audio bar Minecraft's own. Music, a browser, another
 * game still come through; the voice chat and game sounds do not.
 *
 * <p>The interface is created asynchronously and its completion is a COM object the operating
 * system calls back into — which JNA has no ready binding for, so the callback object's vtable is
 * built by hand. Needs Windows 10 build 20348 or newer; where it is missing, capture falls back
 * to plain loopback.
 */
public class ProcessLoopbackCapturer implements AudioCapturer {

	private static final String LOOPBACK_DEVICE = "VAD\\Process_Loopback";
	private static final Guid.GUID IID_IAudioClient = Guid.GUID.fromString("{1CB9AD4C-DBFA-4C32-B178-C2F568A703B2}");
	private static final Guid.GUID IID_IAudioCaptureClient = Guid.GUID.fromString("{C8ADBD64-E71E-48A0-A4DE-185C395CD317}");

	private static final int CLIENT_INITIALIZE = 3;
	private static final int CLIENT_START = 10;
	private static final int CLIENT_STOP = 11;
	private static final int CLIENT_GET_SERVICE = 14;
	private static final int CAPTURE_GET_BUFFER = 3;
	private static final int CAPTURE_RELEASE_BUFFER = 4;
	private static final int CAPTURE_GET_NEXT_PACKET = 5;
	private static final int OPERATION_GET_ACTIVATE_RESULT = 3;

	private static final int VT_BLOB = 65;
	private static final int ACTIVATION_TYPE_PROCESS_LOOPBACK = 1;
	private static final int LOOPBACK_MODE_EXCLUDE = 1;
	private static final int SHARE_MODE_SHARED = 0;
	private static final int STREAMFLAGS_LOOPBACK = 0x00020000;
	private static final long BUFFER_DURATION = 2_000_000L;

	private static final int SAMPLE_RATE = 48_000;
	private static final int CHANNELS = 2;
	private static final int BITS = 16;

	private interface Mmdevapi extends StdCallLibrary {
		Mmdevapi INSTANCE = Native.load("mmdevapi", Mmdevapi.class);

		WinNT.HRESULT ActivateAudioInterfaceAsync(
				WString deviceInterfacePath, Guid.GUID riid, Pointer activationParams,
				Pointer completionHandler, PointerByReference activationOperation);
	}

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

	// Kept alive as fields so the garbage collector cannot free the native callbacks or the
	// hand-built object out from under the operating system while it is calling them.
	@Nullable
	private Callback[] handlerCallbacks;
	@Nullable
	private Memory handlerVtable;
	@Nullable
	private Memory handlerObject;
	private final CountDownLatch activated = new CountDownLatch(1);
	private final PointerByReference asyncOperation = new PointerByReference();

	@Nullable
	private Call client;
	@Nullable
	private Call capture;
	private boolean started;

	@Override
	public boolean isSupported() {
		return true;
	}

	@Override
	public int sampleRate() {
		return SAMPLE_RATE;
	}

	@Override
	public int channels() {
		return CHANNELS;
	}

	@Override
	public void start() throws AudioException {
		Ole32.INSTANCE.CoInitializeEx(Pointer.NULL, 0);

		Pointer params = buildActivationParams();
		Pointer propvariant = buildBlobPropVariant(params);
		Pointer handler = buildCompletionHandler();

		WinNT.HRESULT hr = Mmdevapi.INSTANCE.ActivateAudioInterfaceAsync(
				new WString(LOOPBACK_DEVICE), IID_IAudioClient, propvariant, handler, asyncOperation);
		if (hr.intValue() != 0) {
			throw new AudioException("Process loopback is unavailable on this Windows (0x" + Integer.toHexString(hr.intValue()) + ")");
		}

		try {
			if (!activated.await(3, TimeUnit.SECONDS)) {
				throw new AudioException("Timed out waiting for the audio interface");
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new AudioException("Interrupted while opening audio");
		}

		Call operation = new Call(asyncOperation.getValue());
		IntByReference activateResult = new IntByReference();
		PointerByReference activated = new PointerByReference();
		check(operation.hresult(OPERATION_GET_ACTIVATE_RESULT, activateResult, activated), "get activation result");
		check(activateResult.getValue(), "activate audio client");
		client = new Call(activated.getValue());

		Pointer format = buildFormat();
		check(client.hresult(CLIENT_INITIALIZE,
				SHARE_MODE_SHARED, STREAMFLAGS_LOOPBACK, BUFFER_DURATION, 0L, format, Pointer.NULL), "initialize");

		PointerByReference capturePtr = new PointerByReference();
		check(client.hresult(CLIENT_GET_SERVICE, IID_IAudioCaptureClient, capturePtr), "get capture service");
		capture = new Call(capturePtr.getValue());

		check(client.hresult(CLIENT_START), "start");
		started = true;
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
		if (packetFrames.getValue() == 0) {
			return null;
		}

		PointerByReference data = new PointerByReference();
		IntByReference framesAvailable = new IntByReference();
		IntByReference flags = new IntByReference();
		check(captureClient.hresult(CAPTURE_GET_BUFFER, data, framesAvailable, flags, Pointer.NULL, Pointer.NULL),
				"get buffer");

		int available = framesAvailable.getValue();
		float[] samples = new float[available * CHANNELS];
		boolean silent = (flags.getValue() & 0x2) != 0;
		if (!silent && data.getValue() != null) {
			Pointer buffer = data.getValue();
			for (int i = 0; i < samples.length; i++) {
				samples[i] = buffer.getShort((long) i * Short.BYTES) / 32768f;
			}
		}

		captureClient.hresult(CAPTURE_RELEASE_BUFFER, available);
		return samples;
	}

	/** AUDIOCLIENT_ACTIVATION_PARAMS: type, then the process id to exclude and the exclude mode. */
	private static Pointer buildActivationParams() {
		Memory params = new Memory(12);
		params.setInt(0, ACTIVATION_TYPE_PROCESS_LOOPBACK);
		params.setInt(4, Kernel32.INSTANCE.GetCurrentProcessId());
		params.setInt(8, LOOPBACK_MODE_EXCLUDE);
		return params;
	}

	/** A PROPVARIANT of type BLOB pointing at the activation params, as the call expects. */
	private static Pointer buildBlobPropVariant(Pointer params) {
		Memory propvariant = new Memory(24);
		propvariant.clear();
		propvariant.setShort(0, (short) VT_BLOB);
		propvariant.setInt(8, 12);          // blob size
		propvariant.setPointer(16, params); // blob data
		return propvariant;
	}

	/** WAVEFORMATEX for 48 kHz 16-bit stereo, which the process loopback device is asked to give. */
	private static Pointer buildFormat() {
		Memory format = new Memory(18);
		format.clear();
		format.setShort(0, (short) 1);                       // WAVE_FORMAT_PCM
		format.setShort(2, (short) CHANNELS);
		format.setInt(4, SAMPLE_RATE);
		format.setInt(8, SAMPLE_RATE * CHANNELS * BITS / 8); // avg bytes/sec
		format.setShort(12, (short) (CHANNELS * BITS / 8));  // block align
		format.setShort(14, (short) BITS);
		return format;
	}

	/**
	 * A COM object with a four-entry vtable: the three IUnknown methods and ActivateCompleted,
	 * which the operating system calls when the interface is ready. Built by hand because JNA has
	 * no binding for it.
	 */
	private Pointer buildCompletionHandler() {
		Callback queryInterface = (QueryInterface) (thisPtr, riid, ppvObject) -> {
			// Hand back this object for any interface asked; the caller only ever wants the
			// completion handler, and it never keeps a real reference count.
			ppvObject.setValue(thisPtr);
			return 0;
		};
		Callback addRef = (AddRefRelease) thisPtr -> 1;
		Callback release = (AddRefRelease) thisPtr -> 1;
		Callback activateCompleted = (ActivateCompleted) (thisPtr, operation) -> {
			activated.countDown();
			return 0;
		};

		handlerCallbacks = new Callback[] {queryInterface, addRef, release, activateCompleted};
		int pointer = Native.POINTER_SIZE;
		handlerVtable = new Memory((long) pointer * 4);
		handlerVtable.setPointer(0L, CallbackReference.getFunctionPointer(queryInterface));
		handlerVtable.setPointer((long) pointer, CallbackReference.getFunctionPointer(addRef));
		handlerVtable.setPointer((long) pointer * 2, CallbackReference.getFunctionPointer(release));
		handlerVtable.setPointer((long) pointer * 3, CallbackReference.getFunctionPointer(activateCompleted));

		handlerObject = new Memory(pointer);
		handlerObject.setPointer(0L, handlerVtable);
		return handlerObject;
	}

	public interface QueryInterface extends Callback {
		int invoke(Pointer thisPtr, Pointer riid, PointerByReference ppvObject);
	}

	public interface AddRefRelease extends Callback {
		int invoke(Pointer thisPtr);
	}

	public interface ActivateCompleted extends Callback {
		int invoke(Pointer thisPtr, Pointer operation);
	}

	private static void check(int hresult, String what) throws AudioException {
		if (hresult != 0) {
			throw new AudioException("Process loopback " + what + " failed (0x" + Integer.toHexString(hresult) + ")");
		}
	}

	@Override
	public void stop() {
		if (client != null && started) {
			client.hresult(CLIENT_STOP);
		}
		started = false;
	}

	@Override
	public void close() {
		stop();
		if (capture != null) {
			capture.Release();
			capture = null;
		}
		if (client != null) {
			client.Release();
			client = null;
		}
		// Native callbacks and buffers can be released now that nothing will call back.
		handlerCallbacks = null;
		handlerVtable = null;
		handlerObject = null;
	}
}

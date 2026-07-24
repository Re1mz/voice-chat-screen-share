package io.github.re1mz.screenshare.client.audio;

import com.sun.jna.Platform;
import io.github.re1mz.screenshare.VoiceChatScreenShare;
import org.jetbrains.annotations.Nullable;

/** Picks the audio capture backend for the machine, mirroring the screen capture factory. */
public final class AudioCapture {

	private AudioCapture() {
	}

	@Nullable
	public static AudioCapturer create() {
		if (!Platform.isWindows()) {
			VoiceChatScreenShare.LOGGER.info("No audio capture backend for this system; broadcasts stay silent");
			return null;
		}

		// Prefer capturing everything except Minecraft, so voice chat is not fed back to the
		// people talking. Where that is unavailable (older Windows), fall back to plain loopback,
		// which works but can echo the voice chat.
		try {
			ProcessLoopbackCapturer excluding = new ProcessLoopbackCapturer();
			excluding.start();
			return new StartedCapturer(excluding);
		} catch (AudioException e) {
			VoiceChatScreenShare.LOGGER.info(
					"Capturing everything except Minecraft is unavailable ({}); using plain loopback", e.getMessage());
			return new WindowsAudioCapturer();
		}
	}

	/** Wraps a capturer already started during the fallback probe so it is not started twice. */
	private static final class StartedCapturer implements AudioCapturer {
		private final AudioCapturer delegate;

		StartedCapturer(AudioCapturer delegate) {
			this.delegate = delegate;
		}

		@Override
		public boolean isSupported() {
			return delegate.isSupported();
		}

		@Override
		public int sampleRate() {
			return delegate.sampleRate();
		}

		@Override
		public int channels() {
			return delegate.channels();
		}

		@Override
		public void start() {
			// Already started during the probe.
		}

		@Nullable
		@Override
		public float[] read() throws AudioException {
			return delegate.read();
		}

		@Override
		public void stop() {
			delegate.stop();
		}

		@Override
		public void close() {
			delegate.close();
		}
	}
}

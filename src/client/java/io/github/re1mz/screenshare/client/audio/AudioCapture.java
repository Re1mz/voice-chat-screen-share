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
		if (Platform.isWindows()) {
			return new WindowsAudioCapturer();
		}
		VoiceChatScreenShare.LOGGER.info("No audio capture backend for this system; broadcasts stay silent");
		return null;
	}
}

package io.github.re1mz.screenshare.client.capture;

import com.sun.jna.Platform;
import io.github.re1mz.screenshare.VoiceChatScreenShare;

/**
 * Picks the capture backend for the machine the client is running on.
 */
public final class ScreenCapture {

	private ScreenCapture() {
	}

	public static ScreenCapturer create() {
		if (Platform.isWindows()) {
			return new WindowsScreenCapturer();
		}

		String os = System.getProperty("os.name", "this system");
		VoiceChatScreenShare.LOGGER.info("No screen capture backend for {}, sharing disabled (watching still works)", os);
		return new UnsupportedScreenCapturer("Sharing your screen is not supported on " + os + " yet");
	}
}

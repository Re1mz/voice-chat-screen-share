package io.github.re1mz.screenshare.client.capture;

/**
 * A capture attempt failed. Usually recoverable: the shared window was closed, the monitor
 * was unplugged, or the OS briefly denied access (screen lock, UAC prompt, fullscreen game
 * grabbing the display). Callers should stop the broadcast and tell the player, not crash.
 */
public class CaptureException extends Exception {

	public CaptureException(String message) {
		super(message);
	}

	public CaptureException(String message, Throwable cause) {
		super(message, cause);
	}
}

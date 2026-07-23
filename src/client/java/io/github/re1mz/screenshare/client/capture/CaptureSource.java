package io.github.re1mz.screenshare.client.capture;

/**
 * Something the player can choose to share: a whole monitor, or a single window.
 *
 * <p>{@code handle} is whatever the platform needs to identify it again later — a monitor
 * index on one backend, a native window handle on another. Nothing outside the capture
 * package should interpret it.
 *
 * <p>A source can disappear at any moment: windows get closed, monitors get unplugged.
 * Treat a source obtained from {@link ScreenCapturer#listSources()} as a snapshot that may
 * already be stale by the time the player clicks it.
 */
public record CaptureSource(Kind kind, long handle, String title, int width, int height) {

	public enum Kind {
		MONITOR,
		WINDOW
	}

	public boolean isMonitor() {
		return kind == Kind.MONITOR;
	}
}

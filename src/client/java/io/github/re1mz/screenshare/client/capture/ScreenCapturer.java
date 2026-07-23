package io.github.re1mz.screenshare.client.capture;

import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * Platform-specific screen grabbing, behind an interface so the rest of the mod never has
 * to care which operating system it is running on.
 *
 * <p>Instances are not thread safe. Capture runs on its own thread, away from the render
 * thread, so a slow grab stutters the broadcast rather than the game.
 */
public interface ScreenCapturer extends AutoCloseable {

	/** Whether this backend can capture on the current machine at all. */
	boolean isSupported();

	/**
	 * Monitors and windows the player could pick right now.
	 *
	 * <p>Returns an empty list when unsupported, never null, so callers can present "nothing
	 * to share" the same way whether the platform is missing or the desktop is empty.
	 */
	List<CaptureSource> listSources();

	/**
	 * Begin capturing the given source, replacing any source already being captured.
	 *
	 * @throws CaptureException if the source is gone or the platform refuses access
	 */
	void start(CaptureSource source) throws CaptureException;

	/**
	 * The newest frame, or null if nothing new has been drawn since the last call.
	 *
	 * <p>Null is not an error — it means "ask again later". Backends that cannot tell whether
	 * anything changed simply always return a frame and leave the diffing to the encoder. The
	 * returned array is reused — see {@link CapturedFrame}.
	 */
	@Nullable
	CapturedFrame grabFrame() throws CaptureException;

	/** Stop capturing, keeping the capturer usable for a later {@link #start}. */
	void stop();

	@Override
	void close();
}

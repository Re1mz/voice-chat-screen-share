package io.github.re1mz.screenshare.client.audio;

import org.jetbrains.annotations.Nullable;

/**
 * Platform-specific capture of the sound coming out of the speakers, behind an interface so the
 * rest of the mod never has to know how the operating system exposes it.
 *
 * <p>Not thread safe. Capture runs on its own thread, away from the game, so a slow read stutters
 * the broadcast rather than the game.
 */
public interface AudioCapturer extends AutoCloseable {

	boolean isSupported();

	/** The sample rate the device is running at, valid only after {@link #start}. */
	int sampleRate();

	/** Channel count (usually 2), valid only after {@link #start}. */
	int channels();

	/** Begins capturing the default playback device's output. */
	void start() throws AudioException;

	/**
	 * The audio captured since the last call, as interleaved 32-bit float samples in the range
	 * [-1, 1], or null when nothing new has been produced. Silence still produces samples; null
	 * means the device had no packet ready, which is the cheap idle path.
	 */
	@Nullable
	float[] read() throws AudioException;

	void stop();

	@Override
	void close();
}

package io.github.re1mz.screenshare.client.capture;

/**
 * One grabbed image, as packed 8-bit-per-channel ARGB pixels in row-major order.
 *
 * <p>The array is owned by the capturer and is reused between frames, so consumers must
 * finish with it (or copy it) before asking for the next frame. Copying a 4K desktop every
 * frame is exactly the kind of allocation churn that would make this mod stutter, which is
 * why the buffer is shared rather than freshly allocated.
 */
public record CapturedFrame(int width, int height, int[] argb) {

	public CapturedFrame {
		int expected = width * height;
		if (argb.length < expected) {
			throw new IllegalArgumentException(
					"pixel buffer holds " + argb.length + " ints, need " + expected + " for " + width + "x" + height);
		}
	}
}

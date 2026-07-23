package io.github.re1mz.screenshare.client.codec;

/**
 * Shrinks a captured screen to the resolution being broadcast.
 *
 * <p>Averages every source pixel that falls inside a destination pixel, rather than picking
 * one and throwing the rest away. Cheap sampling looks fine on photographs and terrible on
 * text, and a shared screen is mostly text — dropped pixels turn small type into flickering
 * noise, which also defeats tile diffing, because noise is change.
 *
 * <p>Written by hand rather than through AWT so that capture never has to touch the desktop
 * toolkit, which is fussy to load inside a running game.
 */
public final class FrameScaler {

	private int[] output = new int[0];

	/**
	 * Scales {@code source} into {@code targetWidth}×{@code targetHeight}.
	 *
	 * <p>The returned array is reused between calls. Returns the source array untouched when
	 * no scaling is needed.
	 */
	public int[] scale(int[] source, int sourceWidth, int sourceHeight, int targetWidth, int targetHeight) {
		if (sourceWidth == targetWidth && sourceHeight == targetHeight) {
			return source;
		}
		if (output.length != targetWidth * targetHeight) {
			output = new int[targetWidth * targetHeight];
		}

		for (int y = 0; y < targetHeight; y++) {
			int sourceTop = y * sourceHeight / targetHeight;
			int sourceBottom = Math.max(sourceTop + 1, (y + 1) * sourceHeight / targetHeight);

			for (int x = 0; x < targetWidth; x++) {
				int sourceLeft = x * sourceWidth / targetWidth;
				int sourceRight = Math.max(sourceLeft + 1, (x + 1) * sourceWidth / targetWidth);

				int red = 0;
				int green = 0;
				int blue = 0;
				int samples = 0;
				for (int sy = sourceTop; sy < sourceBottom; sy++) {
					int row = sy * sourceWidth;
					for (int sx = sourceLeft; sx < sourceRight; sx++) {
						int pixel = source[row + sx];
						red += (pixel >> 16) & 0xFF;
						green += (pixel >> 8) & 0xFF;
						blue += pixel & 0xFF;
						samples++;
					}
				}

				output[y * targetWidth + x] =
						0xFF000000 | ((red / samples) << 16) | ((green / samples) << 8) | (blue / samples);
			}
		}
		return output;
	}
}

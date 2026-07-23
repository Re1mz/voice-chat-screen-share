package io.github.re1mz.screenshare.client;

import net.minecraft.client.Minecraft;

/**
 * Where the pinned window lands on screen.
 *
 * <p>Shared so the drawing and the dragging agree on the same rectangle: if they each worked it
 * out separately, the window would end up grabbable somewhere other than where it appears.
 *
 * <p>The height follows the broadcast's own proportions, which the renderer reports as it draws.
 */
public final class PinnedWindowRegion {

	private static final int MARGIN = 6;

	private static volatile int aspectWidth = 16;
	private static volatile int aspectHeight = 9;

	private PinnedWindowRegion() {
	}

	/** Told by the renderer what shape the picture is, so hit testing matches what is drawn. */
	public static void setAspect(int width, int height) {
		if (width > 0 && height > 0) {
			aspectWidth = width;
			aspectHeight = height;
		}
	}

	public static int left() {
		return PinnedWindowSettings.x();
	}

	public static int top() {
		if (PinnedWindowSettings.isPlaced()) {
			return PinnedWindowSettings.y();
		}
		// Never positioned: sit in the bottom-left corner, out of the way of most of the game.
		int screenHeight = Minecraft.getInstance().getWindow().getGuiScaledHeight();
		return screenHeight - height() - MARGIN;
	}

	public static int height() {
		return Math.max(1, PinnedWindowSettings.width() * aspectHeight / aspectWidth);
	}
}

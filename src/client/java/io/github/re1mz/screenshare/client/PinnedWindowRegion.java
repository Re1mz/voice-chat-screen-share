package io.github.re1mz.screenshare.client;

import io.github.re1mz.screenshare.client.RemoteBroadcasts.ViewMode;
import io.github.re1mz.screenshare.client.render.StreamTexture;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;

/**
 * Where the pinned windows land on screen.
 *
 * <p>Shared so the drawing and the input agree on the same rectangles: if they each worked it out
 * separately, a window would end up grabbable or closable somewhere other than where it appears.
 *
 * <p>Windows share a left edge and width; they stack downward from the first. Each one's height
 * follows its own picture's proportions.
 */
public final class PinnedWindowRegion {

	public static final int GAP = 4;
	public static final int MARGIN = 6;
	/** Size of the close and resize corners. */
	public static final int CORNER = 10;

	/** One pinned window's streamer and where it sits. */
	public record Window(UUID streamer, int left, int top, int width, int height) {
		public boolean contains(double mouseX, double mouseY) {
			return mouseX >= left && mouseX < left + width && mouseY >= top && mouseY < top + height;
		}

		public boolean inCloseCorner(double mouseX, double mouseY) {
			return mouseX >= left + width - CORNER && mouseX < left + width
					&& mouseY >= top && mouseY < top + CORNER;
		}

		public boolean inResizeCorner(double mouseX, double mouseY) {
			return mouseX >= left + width - CORNER && mouseX < left + width
					&& mouseY >= top + height - CORNER && mouseY < top + height;
		}
	}

	private PinnedWindowRegion() {
	}

	/** Every window being shown right now, in the order they are stacked. */
	public static List<Window> layout() {
		List<Window> windows = new ArrayList<>();
		int width = PinnedWindowSettings.width();
		int left = PinnedWindowSettings.x();

		// Total height of the stack, so an unplaced stack can sit against the bottom edge.
		List<StreamTexture> textures = new ArrayList<>();
		List<UUID> streamers = new ArrayList<>();
		int totalHeight = 0;
		for (UUID streamer : RemoteBroadcasts.watchingIn(ViewMode.WINDOW)) {
			StreamTexture texture = RemoteBroadcasts.textureFor(streamer);
			if (texture == null || !texture.hasPicture()) {
				continue;
			}
			textures.add(texture);
			streamers.add(streamer);
			totalHeight += Math.max(1, width * texture.height() / texture.width()) + GAP;
		}

		int top = PinnedWindowSettings.isPlaced()
				? PinnedWindowSettings.y()
				: Minecraft.getInstance().getWindow().getGuiScaledHeight() - totalHeight - MARGIN + GAP;

		for (int i = 0; i < textures.size(); i++) {
			StreamTexture texture = textures.get(i);
			int height = Math.max(1, width * texture.height() / texture.width());
			windows.add(new Window(streamers.get(i), left, top, width, height));
			top += height + GAP;
		}
		return windows;
	}
}

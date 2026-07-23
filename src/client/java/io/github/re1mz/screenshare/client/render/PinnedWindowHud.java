package io.github.re1mz.screenshare.client.render;

import io.github.re1mz.screenshare.VoiceChatScreenShare;
import io.github.re1mz.screenshare.client.RemoteBroadcasts;
import io.github.re1mz.screenshare.client.RemoteBroadcasts.ViewMode;
import java.util.UUID;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * Broadcasts pinned to a corner of the screen, watched without leaving the game.
 *
 * <p>Fixed to the bottom-left at a fixed size for now. Making the position and size adjustable
 * from the inventory screen is a later step; the sketch calls for it, but a working window in a
 * sensible spot is the thing to get right first.
 */
public final class PinnedWindowHud {

	private static final Identifier ELEMENT_ID = VoiceChatScreenShare.id("pinned_windows");
	private static final int WIDTH = 160;
	private static final int MARGIN = 6;
	private static final int GAP = 4;
	private static final int BORDER = 0xFF000000;

	private PinnedWindowHud() {
	}

	public static void register() {
		HudElementRegistry.addLast(ELEMENT_ID, (graphics, tickCounter) -> {
			int bottom = Minecraft.getInstance().getWindow().getGuiScaledHeight() - MARGIN;

			for (UUID streamer : RemoteBroadcasts.watchingIn(ViewMode.WINDOW)) {
				StreamTexture texture = RemoteBroadcasts.textureFor(streamer);
				if (texture == null || !texture.hasPicture()) {
					continue;
				}

				int drawHeight = Math.max(1, WIDTH * texture.height() / texture.width());
				int left = MARGIN;
				int top = bottom - drawHeight;

				graphics.fill(left - 1, top - 1, left + WIDTH + 1, bottom + 1, BORDER);
				// Sample the whole texture and scale it into the window. The shorter blit
				// samples a window-sized patch from the corner instead — the whole picture has
				// to be named as the source region for it to be scaled down rather than cropped.
				graphics.blit(RenderPipelines.GUI_TEXTURED, texture.id(),
						left, top, 0f, 0f, WIDTH, drawHeight,
						texture.width(), texture.height(), texture.width(), texture.height());

				// Stack the next window above this one.
				bottom = top - GAP;
			}
		});
	}
}

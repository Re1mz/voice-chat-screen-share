package io.github.re1mz.screenshare.client.render;

import io.github.re1mz.screenshare.VoiceChatScreenShare;
import io.github.re1mz.screenshare.client.PinnedWindowEditor;
import io.github.re1mz.screenshare.client.PinnedWindowRegion;
import io.github.re1mz.screenshare.client.RemoteBroadcasts;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Broadcasts pinned to the screen, watched without leaving the game.
 *
 * <p>The player sets where each window sits and how big it is by dragging it while the inventory
 * is open, which is when the mouse is a cursor and the HUD is still drawn behind. A close cross, a
 * resize corner and a hint appear only then, so nothing clutters normal play.
 */
public final class PinnedWindowHud {

	private static final Identifier ELEMENT_ID = VoiceChatScreenShare.id("pinned_windows");
	private static final int BORDER = 0xFF000000;
	private static final int EDIT_BORDER = 0xFF60C0FF;
	private static final int CLOSE_COLOUR = 0xFFC03030;
	private static final int RESIZE_COLOUR = 0xFF60C0FF;

	private PinnedWindowHud() {
	}

	public static void register() {
		HudElementRegistry.addLast(ELEMENT_ID, (graphics, tickCounter) -> {
			boolean editing = PinnedWindowEditor.isEditable();

			for (PinnedWindowRegion.Window window : PinnedWindowRegion.layout()) {
				StreamTexture texture = RemoteBroadcasts.textureFor(window.streamer());
				if (texture == null || !texture.hasPicture()) {
					continue;
				}

				int left = window.left();
				int top = window.top();
				int width = window.width();
				int height = window.height();

				graphics.fill(left - 1, top - 1, left + width + 1, top + height + 1, editing ? EDIT_BORDER : BORDER);

				// Sample the whole texture and scale it into the window. The shorter blit samples
				// a window-sized patch from the corner instead — the whole picture has to be named
				// as the source region for it to be scaled down rather than cropped.
				graphics.blit(RenderPipelines.GUI_TEXTURED, texture.id(),
						left, top, 0f, 0f, width, height,
						texture.width(), texture.height(), texture.width(), texture.height());

				if (editing) {
					drawCorners(graphics, window);
				}
			}

			if (editing && !PinnedWindowRegion.layout().isEmpty()) {
				PinnedWindowRegion.Window first = PinnedWindowRegion.layout().get(0);
				Component hint = Component.translatable("message.voice-chat-screen-share.window_hint");
				graphics.text(Minecraft.getInstance().font, hint,
						first.left(), first.top() + first.height() + 4, 0xFFFFFFFF, true);
			}
		});
	}

	private static void drawCorners(GuiGraphicsExtractor graphics, PinnedWindowRegion.Window window) {
		int c = PinnedWindowRegion.CORNER;
		int right = window.left() + window.width();

		// Close cross, top-right.
		graphics.fill(right - c, window.top(), right, window.top() + c, CLOSE_COLOUR);
		graphics.text(Minecraft.getInstance().font, Component.literal("x"),
				right - c + 3, window.top() + 1, 0xFFFFFFFF, false);

		// Resize grip, bottom-right.
		int bottom = window.top() + window.height();
		graphics.fill(right - c, bottom - c, right, bottom, RESIZE_COLOUR);
	}
}

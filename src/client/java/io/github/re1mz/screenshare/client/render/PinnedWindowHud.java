package io.github.re1mz.screenshare.client.render;

import io.github.re1mz.screenshare.VoiceChatScreenShare;
import io.github.re1mz.screenshare.client.PinnedWindowEditor;
import io.github.re1mz.screenshare.client.PinnedWindowRegion;
import io.github.re1mz.screenshare.client.PinnedWindowSettings;
import io.github.re1mz.screenshare.client.RemoteBroadcasts;
import io.github.re1mz.screenshare.client.RemoteBroadcasts.ViewMode;
import java.util.UUID;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Broadcasts pinned to the screen, watched without leaving the game.
 *
 * <p>The player sets where it sits and how big it is by dragging it while the inventory is open,
 * which is when the mouse is a cursor and the HUD is still drawn behind. A hint and a corner
 * handle appear only then, so nothing clutters normal play.
 */
public final class PinnedWindowHud {

	private static final Identifier ELEMENT_ID = VoiceChatScreenShare.id("pinned_windows");
	private static final int GAP = 4;
	private static final int BORDER = 0xFF000000;
	private static final int EDIT_BORDER = 0xFF60C0FF;
	private static final int HANDLE_COLOUR = 0xFF60C0FF;

	private PinnedWindowHud() {
	}

	public static void register() {
		HudElementRegistry.addLast(ELEMENT_ID, (graphics, tickCounter) -> {
			boolean editing = PinnedWindowEditor.isEditable();
			int width = PinnedWindowSettings.width();
			int left = PinnedWindowRegion.left();
			int top = PinnedWindowRegion.top();

			for (UUID streamer : RemoteBroadcasts.watchingIn(ViewMode.WINDOW)) {
				StreamTexture texture = RemoteBroadcasts.textureFor(streamer);
				if (texture == null || !texture.hasPicture()) {
					continue;
				}
				PinnedWindowRegion.setAspect(texture.width(), texture.height());

				int drawHeight = Math.max(1, width * texture.height() / texture.width());
				graphics.fill(left - 1, top - 1, left + width + 1, top + drawHeight + 1,
						editing ? EDIT_BORDER : BORDER);

				// Sample the whole texture and scale it into the window. The shorter blit samples
				// a window-sized patch from the corner instead — the whole picture has to be named
				// as the source region for it to be scaled down rather than cropped.
				graphics.blit(RenderPipelines.GUI_TEXTURED, texture.id(),
						left, top, 0f, 0f, width, drawHeight,
						texture.width(), texture.height(), texture.width(), texture.height());

				if (editing) {
					drawEditHints(graphics, left, top, width, drawHeight);
				}

				// Stack any further windows above this one.
				top += drawHeight + GAP;
			}
		});
	}

	private static void drawEditHints(net.minecraft.client.gui.GuiGraphicsExtractor graphics,
			int left, int top, int width, int height) {
		Minecraft minecraft = Minecraft.getInstance();

		// The resize grip, in the corner the drag code treats as the handle.
		int handle = PinnedWindowEditor.HANDLE;
		graphics.fill(left + width - handle, top + height - handle, left + width, top + height, HANDLE_COLOUR);

		Component hint = Component.translatable("message.voice-chat-screen-share.window_hint");
		graphics.text(minecraft.font, hint, left, top + height + 4, 0xFFFFFFFF, true);
	}
}

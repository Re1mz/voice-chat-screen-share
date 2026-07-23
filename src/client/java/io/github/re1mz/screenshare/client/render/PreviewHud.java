package io.github.re1mz.screenshare.client.render;

import io.github.re1mz.screenshare.VoiceChatScreenShare;
import io.github.re1mz.screenshare.client.LocalBroadcast;
import java.util.UUID;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * The streamer's own view of what they are sharing, top right.
 *
 * <p>Being live and seeing what is going out are the same element on purpose. Three separate
 * indicators would crowd the corner next to the vanilla potion effects, and more importantly
 * an indicator that does not show the picture tells you that you are sharing without telling
 * you what.
 */
public final class PreviewHud {

	private static final Identifier ELEMENT_ID = VoiceChatScreenShare.id("live_preview");
	private static final Identifier TEXTURE_ID = VoiceChatScreenShare.id("live_preview_texture");

	private static final int PREVIEW_WIDTH = 80;
	private static final int MARGIN = 6;
	private static final int BORDER = 2;
	private static final int BORDER_COLOUR = 0xFFFF2020;
	private static final int BACKDROP_COLOUR = 0xFF101010;
	private static final int DOT_SIZE = 5;
	private static final int HEAD = 12;
	private static final int HEAD_GAP = 2;

	private static final StreamTexture texture = new StreamTexture(TEXTURE_ID);

	private PreviewHud() {
	}

	public static void register() {
		HudElementRegistry.addLast(ELEMENT_ID, (graphics, tickCounter) -> render(graphics));
	}

	private static void render(GuiGraphicsExtractor graphics) {
		LocalBroadcast.Picture picture = LocalBroadcast.picture();
		if (!LocalBroadcast.isLive() || picture == null) {
			// Free the GPU memory as soon as the broadcast ends rather than holding a
			// megabyte of stale desktop for the rest of the session.
			if (texture.hasPicture()) {
				texture.close();
			}
			return;
		}

		texture.update(picture.argb(), picture.width(), picture.height());

		int previewHeight = Math.max(1, PREVIEW_WIDTH * picture.height() / picture.width());
		int right = Minecraft.getInstance().getWindow().getGuiScaledWidth() - MARGIN;
		int left = right - PREVIEW_WIDTH;
		int top = MARGIN;
		int bottom = top + previewHeight;

		graphics.fill(left - BORDER, top - BORDER, right + BORDER, bottom + BORDER, BORDER_COLOUR);
		graphics.fill(left, top, right, bottom, BACKDROP_COLOUR);

		// The long overload on purpose: it states the drawn size, the sampled region and the
		// texture size separately, so there is nothing to misread. The short one takes four
		// bare floats whose order has changed between versions.
		graphics.blit(RenderPipelines.GUI_TEXTURED, TEXTURE_ID,
				left, top,
				0f, 0f,
				PREVIEW_WIDTH, previewHeight,
				picture.width(), picture.height(),
				picture.width(), picture.height());

		// The recording dot, inside the picture's own corner.
		int dotLeft = left + BORDER + 1;
		int dotTop = top + BORDER + 1;
		graphics.fill(dotLeft, dotTop, dotLeft + DOT_SIZE, dotTop + DOT_SIZE, BORDER_COLOUR);

		renderViewerHeads(graphics, left, bottom + BORDER + 3);
	}

	/**
	 * The faces of everyone watching, in a row under the preview, so the streamer always knows
	 * who is on the other side. The row wraps within the preview's width; a viewer too far away
	 * to be a loaded player shows as a plain square rather than being dropped, so the count still
	 * matches what the live indicator promises.
	 */
	private static void renderViewerHeads(GuiGraphicsExtractor graphics, int left, int top) {
		UUID[] viewers = LocalBroadcast.viewers();
		int perRow = Math.max(1, (PREVIEW_WIDTH + HEAD_GAP) / (HEAD + HEAD_GAP));
		Minecraft minecraft = Minecraft.getInstance();

		for (int i = 0; i < viewers.length; i++) {
			int x = left + (i % perRow) * (HEAD + HEAD_GAP);
			int y = top + (i / perRow) * (HEAD + HEAD_GAP);

			AbstractClientPlayer player = minecraft.level == null ? null : playerOf(viewers[i]);
			if (player != null) {
				PlayerFaceExtractor.extractRenderState(graphics, player.getSkin(), x, y, HEAD);
			} else {
				graphics.fill(x, y, x + HEAD, y + HEAD, 0xFF555555);
			}
		}
	}

	private static AbstractClientPlayer playerOf(UUID id) {
		for (AbstractClientPlayer player : Minecraft.getInstance().level.players()) {
			if (player.getUUID().equals(id)) {
				return player;
			}
		}
		return null;
	}
}

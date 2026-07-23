package io.github.re1mz.screenshare.client.gui;

import io.github.re1mz.screenshare.client.RemoteBroadcasts;
import io.github.re1mz.screenshare.client.render.StreamTexture;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;

/**
 * One broadcast filling the whole window. Escape closes it and stops the watch, so leaving
 * costs nothing to the streamer or the relay.
 *
 * <p>The picture is letterboxed rather than stretched: a 16:10 or ultrawide desktop keeps its
 * shape against black bars instead of squashing everyone's faces.
 */
public class FullscreenViewer extends Screen {

	private final UUID streamer;

	public FullscreenViewer(UUID streamer) {
		super(Component.translatable("screen.voice-chat-screen-share.fullscreen"));
		this.streamer = streamer;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		graphics.fill(0, 0, width, height, 0xFF000000);

		StreamTexture texture = RemoteBroadcasts.textureFor(streamer);
		if (texture == null || !texture.hasPicture()) {
			Component waiting = Component.translatable("screen.voice-chat-screen-share.waiting");
			graphics.text(font, waiting, (width - font.width(waiting.getString())) / 2, height / 2, 0xFFAAAAAA);
			return;
		}

		int tw = texture.width();
		int th = texture.height();
		// Fit inside the window while keeping the picture's own proportions.
		float scale = Math.min(width / (float) tw, height / (float) th);
		int drawWidth = Math.round(tw * scale);
		int drawHeight = Math.round(th * scale);
		int x = (width - drawWidth) / 2;
		int y = (height - drawHeight) / 2;

		// Scale the whole picture into the fitted rectangle. Naming the full texture as the
		// source region is what makes it scale rather than crop to a corner.
		graphics.blit(RenderPipelines.GUI_TEXTURED, texture.id(),
				x, y, 0f, 0f, drawWidth, drawHeight, tw, th, tw, th);
	}

	@Override
	public void onClose() {
		RemoteBroadcasts.unwatch(streamer);
		super.onClose();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}

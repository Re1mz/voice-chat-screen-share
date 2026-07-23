package io.github.re1mz.screenshare.client.render;

import io.github.re1mz.screenshare.VoiceChatScreenShare;
import io.github.re1mz.screenshare.client.PlacementController;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** The "press Escape to finish" prompt shown in the corner while placing a cinema screen. */
public final class PlacementHud {

	private static final Identifier ELEMENT_ID = VoiceChatScreenShare.id("placement_hint");
	private static final int MARGIN = 6;

	private PlacementHud() {
	}

	public static void register() {
		HudElementRegistry.addLast(ELEMENT_ID, (graphics, tickCounter) -> {
			if (!PlacementController.isEditing()) {
				return;
			}
			Minecraft minecraft = Minecraft.getInstance();
			Component hint = Component.translatable("message.voice-chat-screen-share.placement_hint");
			int y = minecraft.getWindow().getGuiScaledHeight() - 12;
			graphics.text(minecraft.font, hint, MARGIN, y, 0xFFFFFFFF, true);
		});
	}
}

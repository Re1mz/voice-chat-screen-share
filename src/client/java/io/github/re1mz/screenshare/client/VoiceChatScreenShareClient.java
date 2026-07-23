package io.github.re1mz.screenshare.client;

import io.github.re1mz.screenshare.client.net.ClientRelay;
import io.github.re1mz.screenshare.client.PinnedWindowEditor;
import io.github.re1mz.screenshare.client.PlacementController;
import io.github.re1mz.screenshare.client.render.HeadIconRenderer;
import net.fabricmc.fabric.api.event.client.player.ClientHotbarScrollEvents;
import io.github.re1mz.screenshare.client.render.HologramRenderer;
import io.github.re1mz.screenshare.client.render.PinnedWindowHud;
import io.github.re1mz.screenshare.client.render.PlacementHud;
import io.github.re1mz.screenshare.client.render.PreviewHud;
import io.github.re1mz.screenshare.net.RelayHandshakePayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public class VoiceChatScreenShareClient implements ClientModInitializer {

	@Override
	public void onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(RelayHandshakePayload.TYPE,
				(payload, context) -> ClientRelay.onHandshake(payload));

		// Everything the relay told us belongs to one server. Leaving throws it away rather
		// than carrying stale broadcasts into the next world.
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			LocalBroadcast.stop();
			RemoteBroadcasts.clear();
			io.github.re1mz.screenshare.client.audio.AudioPlayback.clear();
			PlacementController.clear();
			ClientRelay.onLeftServer();
		});

		// While placing a cinema screen, the scroll wheel moves it instead of changing hotbar
		// slots. Returning false cancels the slot change.
		ClientHotbarScrollEvents.ALLOW.register((inventory, current, next, horizontal, vertical) -> {
			if (!PlacementController.isEditing()) {
				return true;
			}
			com.mojang.blaze3d.platform.Window window = net.minecraft.client.Minecraft.getInstance().getWindow();
			boolean shift = com.mojang.blaze3d.platform.InputConstants.isKeyDown(window, org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_SHIFT)
					|| com.mojang.blaze3d.platform.InputConstants.isKeyDown(window, org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_SHIFT);
			boolean ctrl = com.mojang.blaze3d.platform.InputConstants.isKeyDown(window, org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_CONTROL)
					|| com.mojang.blaze3d.platform.InputConstants.isKeyDown(window, org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_CONTROL);
			boolean alt = com.mojang.blaze3d.platform.InputConstants.isKeyDown(window, org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_ALT)
					|| com.mojang.blaze3d.platform.InputConstants.isKeyDown(window, org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_ALT);
			PlacementController.onScroll(vertical, shift, ctrl, alt);
			return false;
		});

		LocalBroadcast.register();
		RemoteBroadcasts.register();
		PinnedWindowEditor.register();
		io.github.re1mz.screenshare.client.audio.AudioPlayback.register();
		ScreenShareKeys.register();
		PreviewHud.register();
		PinnedWindowHud.register();
		PlacementHud.register();
		HologramRenderer.register();
		HeadIconRenderer.register();
	}
}

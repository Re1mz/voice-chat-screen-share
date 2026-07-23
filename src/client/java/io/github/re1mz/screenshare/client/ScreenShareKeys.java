package io.github.re1mz.screenshare.client;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.re1mz.screenshare.VoiceChatScreenShare;
import io.github.re1mz.screenshare.client.Broadcasts;
import io.github.re1mz.screenshare.client.gui.ScreenShareMenu;
import io.github.re1mz.screenshare.client.net.ClientRelay;
import java.util.UUID;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;

/** Key binds, all rebindable, gathered under the mod's own category in the controls screen. */
public final class ScreenShareKeys {

	/** The mod's own heading in the controls list, rather than being lost among the vanilla ones. */
	private static final KeyMapping.Category CATEGORY =
			KeyMapping.Category.register(VoiceChatScreenShare.id("main"));

	private static KeyMapping openMenu;
	private static KeyMapping toggleBroadcast;
	private static KeyMapping panic;
	private static KeyMapping watchNearest;

	private ScreenShareKeys() {
	}

	public static void register() {
		openMenu = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.voice-chat-screen-share.open_menu",
				InputConstants.Type.KEYSYM,
				InputConstants.KEY_G,
				CATEGORY));

		toggleBroadcast = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.voice-chat-screen-share.toggle_broadcast",
				InputConstants.Type.KEYSYM,
				InputConstants.KEY_B,
				CATEGORY));

		// Deliberately its own key rather than a menu item. When something private appears on
		// screen, hunting through a menu is already too late.
		panic = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.voice-chat-screen-share.panic",
				InputConstants.Type.KEYSYM,
				InputConstants.KEY_DELETE,
				CATEGORY));

		// Watching is done by right clicking a player's icon now, so this has no key by
		// default. It stays registered so anyone who wants a keyboard shortcut can bind one.
		watchNearest = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.voice-chat-screen-share.watch_nearest",
				InputConstants.Type.KEYSYM,
				InputConstants.UNKNOWN.getValue(),
				CATEGORY));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (openMenu.consumeClick()) {
				// consumeClick only reports presses made during gameplay: while any screen is
				// open the key goes to that screen, so there is no open-over-open to guard.
				client.setScreenAndShow(new ScreenShareMenu());
			}

			while (panic.consumeClick()) {
				if (LocalBroadcast.isLive()) {
					LocalBroadcast.stop();
					if (client.player != null) {
						client.player.sendOverlayMessage(
								Component.translatable("message.voice-chat-screen-share.panic"));
					}
				}
			}

			while (toggleBroadcast.consumeClick()) {
				// The key toggles the public broadcast, which asks for confirmation before
				// starting — the same guarded path the menu button uses.
				Broadcasts.togglePublic();
			}

			while (watchNearest.consumeClick()) {
				watchNearestBroadcast(client);
			}
		});
	}

	private static void watchNearestBroadcast(Minecraft client) {
		if (client.player == null || client.level == null) {
			return;
		}

		UUID nearest = null;
		double nearestDistance = Double.MAX_VALUE;
		for (ClientRelay.KnownBroadcast broadcast : ClientRelay.broadcasts()) {
			Player streamer = client.level.getPlayerByUUID(broadcast.streamer());
			if (streamer == null) {
				continue;
			}
			double distance = streamer.distanceToSqr(client.player);
			if (distance < nearestDistance) {
				nearestDistance = distance;
				nearest = broadcast.streamer();
			}
		}

		if (nearest == null) {
			String reason;
			if (!ClientRelay.isAvailable()) {
				reason = "message.voice-chat-screen-share.not_on_server";
			} else if (!ClientRelay.isConnected()) {
				reason = "message.voice-chat-screen-share.relay_unreachable";
			} else {
				reason = "message.voice-chat-screen-share.nobody_sharing";
			}
			client.player.sendOverlayMessage(Component.translatable(reason));
			return;
		}

		boolean wasWatching = RemoteBroadcasts.isWatching(nearest);
		RemoteBroadcasts.toggle(nearest);
		client.player.sendOverlayMessage(Component.translatable(wasWatching
				? "message.voice-chat-screen-share.stopped_watching"
				: "message.voice-chat-screen-share.watching"));
	}
}

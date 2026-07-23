package io.github.re1mz.screenshare;

import io.github.re1mz.screenshare.net.RelayHandshakePayload;
import io.github.re1mz.screenshare.net.RelayServer;
import java.io.IOException;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * Runs the relay alongside the Minecraft server and lets players in.
 *
 * <p>Nothing here runs per tick. The relay lives on its own threads and its own port, so a
 * broadcast that goes wrong slows down its own viewers and nobody else's world.
 */
public final class ScreenShareServer {

	@Nullable
	private static RelayServer relay;
	@Nullable
	private static VoicechatRelayPolicy policy;
	@Nullable
	private static MinecraftServer server;
	private static ServerConfig config = ServerConfig.defaults();

	private ScreenShareServer() {
	}

	/**
	 * Called from the voice chat plugin when any group changes. Deferred to the server thread
	 * so the voice chat side has finished updating who is in which group before the relay reads
	 * it — reading mid-change would re-sync against a state that is about to move.
	 */
	public static void onGroupChanged() {
		MinecraftServer active = server;
		RelayServer running = relay;
		if (active != null && running != null) {
			active.execute(running::reevaluateGroups);
		}
	}

	public static void register() {
		ServerLifecycleEvents.SERVER_STARTED.register(startedServer -> {
			server = startedServer;
			config = ServerConfig.load(startedServer.getServerDirectory().resolve("config"));

			if (!config.enabled()) {
				VoiceChatScreenShare.LOGGER.info("Screen sharing is disabled in the config");
				return;
			}

			policy = new VoicechatRelayPolicy(ScreenSharePlugin::serverApi, config);
			RelayServer started = new RelayServer(policy);
			try {
				started.start(config.port());
				relay = started;
			} catch (IOException e) {
				// Almost always the port being taken or blocked. Say so plainly: an operator
				// reading the log needs to know the mod is off and why, not see a stack trace.
				VoiceChatScreenShare.LOGGER.error(
						"Could not open the screen share relay on port {}: {}. Screen sharing is unavailable.",
						config.port(), e.getMessage());
			}
		});

		ServerLifecycleEvents.SERVER_STOPPING.register(stoppingServer -> {
			if (relay != null) {
				relay.stop();
				relay = null;
			}
			server = null;
		});

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			RelayServer running = relay;
			if (running == null) {
				return;
			}

			ServerPlayer player = handler.getPlayer();
			// Players without the mod cannot read this, and telling them anyway would be a
			// disconnect for an unknown payload on stricter setups.
			if (!ServerPlayNetworking.canSend(player, RelayHandshakePayload.TYPE)) {
				return;
			}

			UUID secret = running.issueSecret(player.getUUID());
			ServerPlayNetworking.send(player, new RelayHandshakePayload(
					config.publicHost(), config.port(), secret));
		});

		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			RelayServer running = relay;
			if (running != null) {
				// Their secret dies with the session, and anything they were sharing stops.
				running.revokePlayer(handler.getPlayer().getUUID());
			}
		});
	}

	@Nullable
	public static RelayServer relay() {
		return relay;
	}

	public static ServerConfig config() {
		return config;
	}
}

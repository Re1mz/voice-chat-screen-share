package io.github.re1mz.screenshare.client.net;

import io.github.re1mz.screenshare.VoiceChatScreenShare;
import io.github.re1mz.screenshare.client.CinemaPlacement;
import io.github.re1mz.screenshare.net.RelayHandshakePayload;
import io.github.re1mz.screenshare.net.StreamPacket;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

/**
 * The client's view of the relay: what the server told us, and what is being broadcast.
 *
 * <p>Connecting is deferred until the player actually shares or watches something. Most
 * players on a server are doing neither, and holding an idle socket open for all of them
 * costs the server for nothing.
 */
public final class ClientRelay {

	/** A broadcast we have been told about. */
	public record KnownBroadcast(UUID streamer, boolean groupOnly, int width, int height) {}

	public interface Listener {
		default void onBroadcastsChanged() {
		}

		default void onFrame(StreamPacket.Frame frame) {
		}

		default void onViewersChanged(UUID streamer, UUID[] viewers) {
		}

		/** Somebody just started watching us, and needs a whole picture rather than a patch. */
		default void onViewerJoined(UUID viewer) {
		}

		default void onAudio(StreamPacket.Audio audio) {
		}

		/** The relay stopped our own broadcast, e.g. because we left the group it was for. */
		default void onOwnBroadcastStopped() {
		}

		default void onFailure(String reason) {
		}
	}

	private static final List<Listener> listeners = new CopyOnWriteArrayList<>();
	private static final Map<UUID, KnownBroadcast> broadcasts = new ConcurrentHashMap<>();
	/** Cinema placements by streamer. Absence means eye mode: follow the streamer's head. */
	private static final Map<UUID, CinemaPlacement> placements = new ConcurrentHashMap<>();

	@Nullable
	private static RelayHandshakePayload handshake;
	@Nullable
	private static RelayClient client;

	private ClientRelay() {
	}

	public static void addListener(Listener listener) {
		listeners.add(listener);
	}

	/** Called when the server hands us the relay address and our secret, as we join. */
	public static void onHandshake(RelayHandshakePayload payload) {
		handshake = payload;
		VoiceChatScreenShare.LOGGER.info("Screen sharing available on port {}", payload.port());

		// Connect straight away rather than waiting for the player to want something. Learning
		// that somebody is broadcasting requires being connected, and deciding to watch
		// requires knowing they are broadcasting — deferring the connection means neither ever
		// happens. The cost is one idle socket per player, which is what the voice chat holds
		// anyway.
		connect();
	}

	/** Called when leaving a world: nothing here survives into the next one. */
	public static void onLeftServer() {
		disconnect();
		handshake = null;
		broadcasts.clear();
		placements.clear();
	}

	/** The cinema placement for a streamer, or null when they are in eye mode. */
	@Nullable
	public static CinemaPlacement placementOf(UUID streamer) {
		return placements.get(streamer);
	}

	public static boolean isAvailable() {
		return handshake != null;
	}

	public static boolean isConnected() {
		return client != null && client.isConnected();
	}

	public static List<KnownBroadcast> broadcasts() {
		return List.copyOf(broadcasts.values());
	}

	@Nullable
	public static KnownBroadcast broadcastOf(UUID streamer) {
		return broadcasts.get(streamer);
	}

	/**
	 * Opens the relay connection if it is not already open.
	 *
	 * @return false when the server never offered one, meaning the mod is off there
	 */
	public static boolean connect() {
		RelayHandshakePayload payload = handshake;
		if (payload == null) {
			return false;
		}
		if (client != null) {
			return true;
		}

		Minecraft minecraft = Minecraft.getInstance();
		UUID player = minecraft.getUser().getProfileId();
		String host = payload.host().isBlank() ? currentServerHost() : payload.host();
		if (host == null) {
			VoiceChatScreenShare.LOGGER.warn("Cannot work out which host to reach the relay on");
			return false;
		}

		RelayClient connecting = new RelayClient(new RelayListener());
		try {
			connecting.connect(host, payload.port(), player, payload.secret());
			client = connecting;
			return true;
		} catch (IOException e) {
			// Usually the operator opened the game port but not this one.
			VoiceChatScreenShare.LOGGER.warn("Could not reach the screen share relay at {}:{} — {}",
					host, payload.port(), e.getMessage());
			notifyFailure("Could not reach the screen share relay");
			return false;
		}
	}

	public static void disconnect() {
		if (client != null) {
			client.close();
			client = null;
		}
	}

	@Nullable
	public static RelayClient client() {
		return client;
	}

	@Nullable
	private static UUID localPlayer() {
		return Minecraft.getInstance().getUser().getProfileId();
	}

	/** The address this client is playing on, which is where the relay lives by default. */
	@Nullable
	private static String currentServerHost() {
		var connection = Minecraft.getInstance().getConnection();
		if (connection == null) {
			return null;
		}
		SocketAddress address = connection.getConnection().getRemoteAddress();
		if (address instanceof InetSocketAddress inet) {
			return inet.getHostString();
		}
		// A single player world connects over an in-memory channel with no address at all.
		return "127.0.0.1";
	}

	private static void notifyFailure(String reason) {
		for (Listener listener : listeners) {
			listener.onFailure(reason);
		}
	}

	/** Relay events arrive on a network thread and are handed straight to listeners. */
	private static final class RelayListener implements RelayClient.Listener {
		@Override
		public void onConnected() {
			VoiceChatScreenShare.LOGGER.info("Connected to the screen share relay");
		}

		@Override
		public void onPacket(StreamPacket packet) {
			switch (packet) {
				case StreamPacket.BroadcastStarted p -> {
					broadcasts.put(p.streamer(), new KnownBroadcast(
							p.streamer(), p.groupOnly(), p.width(), p.height()));
					listeners.forEach(Listener::onBroadcastsChanged);
				}
				case StreamPacket.BroadcastStopped p -> {
					broadcasts.remove(p.streamer());
					placements.remove(p.streamer());
					// The relay stops our own broadcast when we leave the group it was for; obey
					// it rather than keep capturing into a relay that no longer forwards.
					if (p.streamer().equals(localPlayer())) {
						listeners.forEach(listener -> listener.onOwnBroadcastStopped());
					}
					listeners.forEach(Listener::onBroadcastsChanged);
				}
				case StreamPacket.Placement p -> {
					if (p.cinema()) {
						placements.put(p.streamer(), new CinemaPlacement(
								new net.minecraft.world.phys.Vec3(p.x(), p.y(), p.z()), p.scale(), p.yaw(), p.tilt()));
					} else {
						placements.remove(p.streamer());
					}
				}
				case StreamPacket.Frame frame -> listeners.forEach(listener -> listener.onFrame(frame));
				case StreamPacket.Audio audio -> listeners.forEach(listener -> listener.onAudio(audio));
				case StreamPacket.Subscribe p ->
						listeners.forEach(listener -> listener.onViewerJoined(p.streamer()));
				case StreamPacket.ViewerUpdate p ->
						listeners.forEach(listener -> listener.onViewersChanged(p.streamer(), p.viewers()));
				case StreamPacket.Failure p -> {
					VoiceChatScreenShare.LOGGER.warn("Relay refused: {}", p.reason());
					notifyFailure(p.reason());
				}
				default -> {
					// Client-to-relay packets echoed back, or something from a newer server.
				}
			}
		}

		@Override
		public void onDisconnected(@Nullable String reason) {
			broadcasts.clear();
			client = null;
			listeners.forEach(Listener::onBroadcastsChanged);
			if (reason != null) {
				VoiceChatScreenShare.LOGGER.info("Screen share relay disconnected: {}", reason);
			}
		}
	}
}

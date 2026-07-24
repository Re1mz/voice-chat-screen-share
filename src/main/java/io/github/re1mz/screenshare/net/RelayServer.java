package io.github.re1mz.screenshare.net;

import io.github.re1mz.screenshare.VoiceChatScreenShare;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.jetbrains.annotations.Nullable;

/**
 * Receives frames from streamers and fans them out to whoever is watching.
 *
 * <p>Runs beside the Minecraft server on its own port, the same arrangement Simple Voice Chat
 * uses, so nothing here touches the game tick. A stalled broadcast can never stall the world.
 *
 * <p>One virtual thread per connection, two per client counting the writer. These cost
 * almost nothing on Java 25, which buys straightforward blocking code instead of an
 * asynchronous state machine.
 */
public class RelayServer {

	private final RelayPolicy policy;
	private final RelaySessions sessions;
	private final Map<UUID, RelayConnection> connections = new ConcurrentHashMap<>();
	/**
	 * Secrets handed out over the game connection, which the server has already authenticated.
	 * A player proves they are themselves by presenting one; nobody can invent one, because
	 * the relay only accepts secrets it issued.
	 */
	private final Map<UUID, UUID> secrets = new ConcurrentHashMap<>();

	@Nullable
	private ServerSocket serverSocket;
	@Nullable
	private ExecutorService executor;
	private volatile boolean running;

	public RelayServer(RelayPolicy policy) {
		this.policy = policy;
		this.sessions = new RelaySessions(policy);
	}

	public void start(int port) throws IOException {
		if (running) {
			throw new IllegalStateException("Relay is already running");
		}
		serverSocket = new ServerSocket(port);
		executor = Executors.newVirtualThreadPerTaskExecutor();
		running = true;

		executor.submit(this::acceptLoop);
		VoiceChatScreenShare.LOGGER.info("Screen share relay listening on port {}", port);
	}

	public void stop() {
		running = false;
		try {
			if (serverSocket != null) {
				serverSocket.close();
			}
		} catch (IOException ignored) {
			// Closing a listener that already failed is not interesting.
		}
		for (RelayConnection connection : connections.values()) {
			connection.close();
		}
		connections.clear();
		secrets.clear();
		if (executor != null) {
			executor.shutdownNow();
		}
		VoiceChatScreenShare.LOGGER.info("Screen share relay stopped");
	}

	/** Issues this player's connection secret, replacing any previous one. */
	public UUID issueSecret(UUID player) {
		UUID secret = UUID.randomUUID();
		secrets.put(player, secret);
		return secret;
	}

	/** Called when a player leaves the game: their secret dies with the session. */
	public void revokePlayer(UUID player) {
		secrets.remove(player);
		RelayConnection connection = connections.remove(player);
		if (connection != null) {
			connection.close();
		}
		endBroadcast(player);
		sessions.disconnect(player);
	}

	public RelaySessions sessions() {
		return sessions;
	}

	/**
	 * Re-checks who may see each group broadcast after the groups themselves changed.
	 *
	 * <p>Group membership is only looked at when a broadcast starts; nothing watches it
	 * afterwards. So when someone leaves a group, they keep being told about broadcasts they
	 * can no longer see, and the person they left keeps streaming to a group they no longer
	 * belong to. Called on every voice-chat group event to put that right.
	 */
	public void reevaluateGroups() {
		// A group broadcast whose owner no longer has a group reaches nobody; stop it.
		for (UUID streamer : sessions.streamers()) {
			RelaySessions.Broadcast broadcast = sessions.broadcastOf(streamer);
			if (broadcast != null && broadcast.groupOnly() && !policy.mayBroadcast(streamer, true)) {
				endBroadcast(streamer);
			}
		}

		// For the rest, re-sync each connected player: tell them about group broadcasts they
		// can now see, and retract the ones they no longer can.
		for (UUID streamer : sessions.streamers()) {
			RelaySessions.Broadcast broadcast = sessions.broadcastOf(streamer);
			if (broadcast == null || !broadcast.groupOnly()) {
				continue;
			}

			for (Map.Entry<UUID, RelayConnection> entry : connections.entrySet()) {
				UUID viewer = entry.getKey();
				if (viewer.equals(streamer)) {
					continue;
				}

				if (policy.isSameGroup(viewer, streamer)) {
					entry.getValue().send(new StreamPacket.BroadcastStarted(
							streamer, true, broadcast.width(), broadcast.height()));
				} else {
					entry.getValue().send(new StreamPacket.BroadcastStopped(streamer));
					if (sessions.viewersOf(streamer).contains(viewer)) {
						sessions.unsubscribe(viewer, streamer);
						notifyViewers(streamer);
					}
				}
			}
		}
	}

	/** The port actually bound, which differs from the requested one when 0 was asked for. */
	public int port() {
		return serverSocket == null ? -1 : serverSocket.getLocalPort();
	}

	private void acceptLoop() {
		ServerSocket listener = serverSocket;
		while (running && listener != null && !listener.isClosed()) {
			try {
				Socket socket = listener.accept();
				socket.setTcpNoDelay(true);
				RelayConnection connection = new RelayConnection(socket);
				executor.submit(connection::writeLoop);
				executor.submit(() -> {
					connection.readLoop(this::handle);
					onDisconnected(connection);
				});
			} catch (IOException e) {
				if (running) {
					VoiceChatScreenShare.LOGGER.warn("Relay stopped accepting connections: {}", e.getMessage());
				}
				return;
			}
		}
	}

	private void handle(RelayConnection connection, StreamPacket packet) {
		if (!connection.isAuthenticated()) {
			// Nothing but a valid greeting is accepted before we know who this is.
			if (packet instanceof StreamPacket.Hello hello) {
				authenticate(connection, hello);
			} else {
				connection.sendAndClose(new StreamPacket.Failure("Say hello first"));
			}
			return;
		}

		UUID player = connection.player();
		switch (packet) {
			case StreamPacket.StartBroadcast p -> beginBroadcast(connection, player, p);
			case StreamPacket.StopBroadcast ignored -> endBroadcast(player);
			case StreamPacket.Frame frame -> forwardFrame(player, frame);
			case StreamPacket.Placement placement -> forwardPlacement(player, placement);
			case StreamPacket.Audio audio -> forwardAudio(player, audio);
			case StreamPacket.Subscribe p -> subscribe(connection, player, p.streamer());
			case StreamPacket.Unsubscribe p -> {
				sessions.unsubscribe(player, p.streamer());
				notifyViewers(p.streamer());
			}
			// A client sending server-to-client packets is either broken or probing. Ignore it
			// rather than acting on it.
			default -> VoiceChatScreenShare.LOGGER.debug("Ignoring {} from a client", packet.getClass().getSimpleName());
		}
	}

	private void authenticate(RelayConnection connection, StreamPacket.Hello hello) {
		if (hello.protocolVersion() != Protocol.VERSION) {
			connection.sendAndClose(new StreamPacket.Failure(
					"This server runs a different version of the screen share mod"));
			return;
		}

		UUID expected = secrets.get(hello.player());
		if (expected == null || !expected.equals(hello.secret())) {
			// Deliberately vague: telling an attacker which half was wrong helps them.
			connection.sendAndClose(new StreamPacket.Failure("Not authorised"));
			return;
		}

		connection.bindPlayer(hello.player());
		RelayConnection previous = connections.put(hello.player(), connection);
		if (previous != null) {
			previous.close();
		}

		connection.send(new StreamPacket.Welcome(Protocol.VERSION));
		for (RelaySessions.Broadcast broadcast : sessions.visibleTo(hello.player())) {
			connection.send(new StreamPacket.BroadcastStarted(
					broadcast.streamer(), broadcast.groupOnly(), broadcast.width(), broadcast.height()));
		}
	}

	private void beginBroadcast(RelayConnection connection, UUID player, StreamPacket.StartBroadcast request) {
		String refusal = sessions.startBroadcast(
				player, request.groupOnly(), request.width(), request.height());
		if (refusal != null) {
			connection.send(new StreamPacket.Failure(refusal));
			return;
		}

		announce(new StreamPacket.BroadcastStarted(
				player, request.groupOnly(), request.width(), request.height()), player, request.groupOnly());
	}

	private void endBroadcast(UUID player) {
		if (!sessions.isBroadcasting(player)) {
			return;
		}
		sessions.stopBroadcast(player);

		// Tell everyone connected, not just the viewers or the current group. A broadcast can end
		// because its streamer left the group it was for, and by then the streamer is in no group,
		// so any group-filtered message would reach nobody — leaving the broadcast stuck in the
		// former members' lists and the streamer still capturing. A BroadcastStopped for an
		// unknown streamer is a harmless no-op on the receiving client.
		StreamPacket stopped = new StreamPacket.BroadcastStopped(player);
		for (RelayConnection connection : connections.values()) {
			connection.send(stopped);
		}
	}

	/** Sends to every connected player allowed to know about {@code streamer}'s broadcast. */
	private void announce(StreamPacket packet, UUID streamer, boolean groupOnly) {
		for (Map.Entry<UUID, RelayConnection> entry : connections.entrySet()) {
			if (entry.getKey().equals(streamer)) {
				continue;
			}
			if (groupOnly && !policy.isSameGroup(entry.getKey(), streamer)) {
				continue;
			}
			entry.getValue().send(packet);
		}
	}

	private void forwardFrame(UUID streamer, StreamPacket.Frame frame) {
		if (!sessions.isBroadcasting(streamer)) {
			return;
		}

		// Stamp the sender's name on before forwarding, so a viewer watching two people can
		// tell the frames apart. Clients never label their own.
		StreamPacket.Frame labelled = new StreamPacket.Frame(
				streamer, frame.frameId(), frame.timestampMillis(), frame.width(), frame.height(),
				frame.keyframe(), frame.tileIndices(), frame.atlasJpeg());

		for (UUID viewer : sessions.viewersOf(streamer)) {
			RelayConnection connection = connections.get(viewer);
			if (connection != null) {
				connection.send(labelled);
			}
		}
	}

	private void forwardAudio(UUID streamer, StreamPacket.Audio audio) {
		if (!sessions.isBroadcasting(streamer)) {
			return;
		}
		StreamPacket.Audio labelled = new StreamPacket.Audio(streamer, audio.sequence(), audio.opus());
		for (UUID viewer : sessions.viewersOf(streamer)) {
			RelayConnection connection = connections.get(viewer);
			if (connection != null) {
				connection.send(labelled);
			}
		}
	}

	private void forwardPlacement(UUID streamer, StreamPacket.Placement placement) {
		if (!sessions.isBroadcasting(streamer)) {
			return;
		}
		StreamPacket.Placement labelled = new StreamPacket.Placement(
				streamer, placement.cinema(), placement.x(), placement.y(), placement.z(),
				placement.scale(), placement.yaw(), placement.tilt());
		for (UUID viewer : sessions.viewersOf(streamer)) {
			RelayConnection connection = connections.get(viewer);
			if (connection != null) {
				connection.send(labelled);
			}
		}
	}

	private void subscribe(RelayConnection connection, UUID viewer, UUID streamer) {
		String refusal = sessions.subscribe(viewer, streamer);
		if (refusal != null) {
			connection.send(new StreamPacket.Failure(refusal));
			return;
		}
		notifyViewers(streamer);

		// A late viewer would otherwise stare at nothing until the next scheduled keyframe.
		RelayConnection streamerConnection = connections.get(streamer);
		if (streamerConnection != null) {
			streamerConnection.send(new StreamPacket.Subscribe(viewer));
		}
	}

	/** Tells a streamer who is watching them, for the faces under their preview. */
	private void notifyViewers(UUID streamer) {
		RelayConnection connection = connections.get(streamer);
		if (connection == null) {
			return;
		}
		Set<UUID> viewers = sessions.viewersOf(streamer);
		connection.send(new StreamPacket.ViewerUpdate(streamer, viewers.toArray(UUID[]::new)));
	}

	private void onDisconnected(RelayConnection connection) {
		UUID player = connection.player();
		if (player == null) {
			return;
		}
		connections.remove(player, connection);
		endBroadcast(player);

		// Capture this before disconnecting, or there is nothing left to tell who lost a viewer.
		Set<UUID> wasWatching = sessions.watching(player);
		sessions.disconnect(player);
		for (UUID streamer : wasWatching) {
			notifyViewers(streamer);
		}

		if (connection.droppedFrames() > 0) {
			VoiceChatScreenShare.LOGGER.debug("{} dropped {} frames while connected",
					player, connection.droppedFrames());
		}
	}
}

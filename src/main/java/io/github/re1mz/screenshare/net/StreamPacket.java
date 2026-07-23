package io.github.re1mz.screenshare.net;

import java.util.UUID;

/**
 * Everything that travels between a client and the relay.
 *
 * <p>Video does not go through the game connection. Minecraft's own channel is built for
 * small, ordered, reliable game events, and pushing megabytes of picture data through it
 * would stall the server tick for everyone, including players who are not watching anything.
 * The relay is a separate socket for the same reason Simple Voice Chat runs its own port.
 */
public sealed interface StreamPacket {

	// ---- client to relay ----

	/**
	 * First thing a client sends. The secret is not a password the player knows — the server
	 * mod hands each player a fresh random one over the ordinary game connection, and the
	 * relay only accepts secrets it issued. Without it anyone who can reach the port could
	 * claim to be any player and watch broadcasts they were never shown.
	 */
	record Hello(int protocolVersion, UUID player, UUID secret) implements StreamPacket {}

	/** Begin broadcasting. {@code groupOnly} keeps it inside the player's voice chat group. */
	record StartBroadcast(boolean groupOnly, int width, int height) implements StreamPacket {}

	record StopBroadcast() implements StreamPacket {}

	/** Ask to receive a player's frames. Nothing is sent until somebody asks. */
	record Subscribe(UUID streamer) implements StreamPacket {}

	record Unsubscribe(UUID streamer) implements StreamPacket {}

	// ---- relay to client ----

	record Welcome(int protocolVersion) implements StreamPacket {}

	record BroadcastStarted(UUID streamer, boolean groupOnly, int width, int height) implements StreamPacket {}

	record BroadcastStopped(UUID streamer) implements StreamPacket {}

	/** Who is currently watching a broadcast, so the streamer can see their faces. */
	record ViewerUpdate(UUID streamer, UUID[] viewers) implements StreamPacket {}

	record Failure(String reason) implements StreamPacket {}

	// ---- both directions ----

	/**
	 * One encoded frame. Sent by the streamer with {@code streamer} left null, and forwarded
	 * by the relay with it filled in, so a viewer watching two people can tell them apart.
	 *
	 * <p>{@code timestampMillis} is unused so far. It is carried from the start so an audio
	 * track can be lined up against video later without changing the format — synchronisation
	 * retrofitted afterwards is the expensive kind.
	 */
	record Frame(
			UUID streamer,
			int frameId,
			long timestampMillis,
			int width,
			int height,
			boolean keyframe,
			int[] tileIndices,
			byte[] atlasJpeg) implements StreamPacket {}

	/**
	 * Where the streamer has placed their screen. Sent by the streamer with {@code streamer}
	 * null and stamped by the relay, like {@link Frame}.
	 *
	 * <p>{@code cinema} false means the streamer went back to eye mode, and the viewer should
	 * forget any fixed placement and follow the streamer's head again.
	 */
	record Placement(
			UUID streamer,
			boolean cinema,
			double x,
			double y,
			double z,
			float scale,
			float yaw,
			float tilt) implements StreamPacket {}

	/**
	 * One 20 ms Opus frame of the streamer's desktop audio. Sent with {@code streamer} null and
	 * stamped by the relay, like {@link Frame}. {@code sequence} lets a viewer put frames back in
	 * order and notice gaps.
	 */
	record Audio(UUID streamer, int sequence, byte[] opus) implements StreamPacket {}
}

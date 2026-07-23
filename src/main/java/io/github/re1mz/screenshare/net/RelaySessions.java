package io.github.re1mz.screenshare.net;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.Nullable;

/**
 * Who is broadcasting, who is watching whom.
 *
 * <p>All the relay's decisions live here, deliberately free of sockets so they can be tested
 * directly. Every method is safe to call from several connection threads at once.
 */
public class RelaySessions {

	/** A broadcast in progress. */
	public record Broadcast(UUID streamer, boolean groupOnly, int width, int height) {}

	private final RelayPolicy policy;
	private final Map<UUID, Broadcast> broadcasts = new ConcurrentHashMap<>();
	private final Map<UUID, Set<UUID>> viewersByStreamer = new ConcurrentHashMap<>();
	private final Map<UUID, Set<UUID>> streamersByViewer = new ConcurrentHashMap<>();

	public RelaySessions(RelayPolicy policy) {
		this.policy = policy;
	}

	/**
	 * Registers a broadcast.
	 *
	 * @return null on success, or why it was refused
	 */
	@Nullable
	public String startBroadcast(UUID streamer, boolean groupOnly, int width, int height) {
		if (!policy.mayBroadcast(streamer, groupOnly)) {
			return "Broadcasting is not allowed here";
		}
		if (width <= 0 || height <= 0 || width > 4096 || height > 4096) {
			return "Refusing a " + width + "x" + height + " broadcast";
		}
		if (height > policy.maxBroadcastHeight()) {
			return "This server allows at most " + policy.maxBroadcastHeight() + "p";
		}
		broadcasts.put(streamer, new Broadcast(streamer, groupOnly, width, height));
		return null;
	}

	/** Ends a broadcast and drops everyone watching it. Returns who was watching. */
	public Set<UUID> stopBroadcast(UUID streamer) {
		broadcasts.remove(streamer);
		Set<UUID> viewers = viewersByStreamer.remove(streamer);
		if (viewers == null) {
			return Set.of();
		}
		for (UUID viewer : viewers) {
			Set<UUID> watching = streamersByViewer.get(viewer);
			if (watching != null) {
				watching.remove(streamer);
			}
		}
		return viewers;
	}

	/**
	 * Subscribes a viewer to a broadcast.
	 *
	 * @return null on success, or why it was refused
	 */
	@Nullable
	public String subscribe(UUID viewer, UUID streamer) {
		Broadcast broadcast = broadcasts.get(streamer);
		if (broadcast == null) {
			return "That player is not broadcasting";
		}
		if (viewer.equals(streamer)) {
			// The streamer sees their own screen through the local preview, not a round trip
			// through the relay.
			return "You cannot watch your own broadcast";
		}
		if (broadcast.groupOnly() && !policy.isSameGroup(viewer, streamer)) {
			return "That broadcast is only for their voice group";
		}

		Set<UUID> watching = streamersByViewer.computeIfAbsent(viewer, key -> concurrentSet());
		if (!watching.contains(streamer) && watching.size() >= policy.maxSubscriptionsPerViewer()) {
			return "You are already watching " + watching.size() + " broadcasts";
		}

		watching.add(streamer);
		viewersByStreamer.computeIfAbsent(streamer, key -> concurrentSet()).add(viewer);
		return null;
	}

	public void unsubscribe(UUID viewer, UUID streamer) {
		Set<UUID> viewers = viewersByStreamer.get(streamer);
		if (viewers != null) {
			viewers.remove(viewer);
		}
		Set<UUID> watching = streamersByViewer.get(viewer);
		if (watching != null) {
			watching.remove(streamer);
		}
	}

	/** Cleans up after a player drops off, whether they were streaming, watching, or both. */
	public void disconnect(UUID player) {
		stopBroadcast(player);

		Set<UUID> watching = streamersByViewer.remove(player);
		if (watching != null) {
			for (UUID streamer : watching) {
				Set<UUID> viewers = viewersByStreamer.get(streamer);
				if (viewers != null) {
					viewers.remove(player);
				}
			}
		}
	}

	/** Who should receive this streamer's frames. Empty when nobody is watching. */
	public Set<UUID> viewersOf(UUID streamer) {
		Set<UUID> viewers = viewersByStreamer.get(streamer);
		return viewers == null ? Set.of() : Set.copyOf(viewers);
	}

	/** Which broadcasts this player is currently watching. */
	public Set<UUID> watching(UUID viewer) {
		Set<UUID> streamers = streamersByViewer.get(viewer);
		return streamers == null ? Set.of() : Set.copyOf(streamers);
	}

	@Nullable
	public Broadcast broadcastOf(UUID streamer) {
		return broadcasts.get(streamer);
	}

	public boolean isBroadcasting(UUID streamer) {
		return broadcasts.containsKey(streamer);
	}

	/** Broadcasts this player is allowed to know about, for populating menus on join. */
	public List<Broadcast> visibleTo(UUID viewer) {
		List<Broadcast> visible = new ArrayList<>();
		for (Broadcast broadcast : broadcasts.values()) {
			if (broadcast.streamer().equals(viewer)) {
				continue;
			}
			if (broadcast.groupOnly() && !policy.isSameGroup(viewer, broadcast.streamer())) {
				continue;
			}
			visible.add(broadcast);
		}
		return visible;
	}

	private static Set<UUID> concurrentSet() {
		return ConcurrentHashMap.newKeySet();
	}

	/** Snapshot of every live broadcast, for shutdown and diagnostics. */
	public Set<UUID> streamers() {
		return new HashSet<>(broadcasts.keySet());
	}
}

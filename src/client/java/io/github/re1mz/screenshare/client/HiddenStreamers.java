package io.github.re1mz.screenshare.client;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Streamers this player never wants to see.
 *
 * <p>Somebody will eventually broadcast something the people around them did not want to look
 * at, and the answer to that cannot be "leave the server". A hidden streamer's icon goes grey
 * and stops responding, which reads as deliberate rather than broken.
 *
 * <p>Kept per session for now; it will want saving to disk alongside the rest of the client
 * settings, because being made to hide the same person twice is its own kind of failure.
 */
public final class HiddenStreamers {

	private static final Set<UUID> hidden = ConcurrentHashMap.newKeySet();

	private HiddenStreamers() {
	}

	public static boolean isHidden(UUID streamer) {
		return hidden.contains(streamer);
	}

	public static void hide(UUID streamer) {
		hidden.add(streamer);
		// Whatever is on screen from them goes now, not at the end of the broadcast.
		RemoteBroadcasts.unwatch(streamer);
	}

	public static void show(UUID streamer) {
		hidden.remove(streamer);
	}

	public static void toggle(UUID streamer) {
		if (isHidden(streamer)) {
			show(streamer);
		} else {
			hide(streamer);
		}
	}

	public static Set<UUID> all() {
		return Set.copyOf(hidden);
	}
}

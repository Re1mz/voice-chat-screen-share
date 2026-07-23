package io.github.re1mz.screenshare.net;

import java.util.UUID;

/**
 * The rules the relay enforces, kept out of the relay itself.
 *
 * <p>Answering "are these two in the same voice group" needs Simple Voice Chat and a running
 * Minecraft server; keeping it behind an interface means the relay's own logic — who may
 * watch whom, what happens when someone disconnects — can be tested without either.
 */
public interface RelayPolicy {

	/** Whether the two players share a voice chat group right now. */
	boolean isSameGroup(UUID a, UUID b);

	/** Whether this player is allowed to broadcast at all. Operators can turn this off. */
	boolean mayBroadcast(UUID player, boolean groupOnly);

	/** How many broadcasts one viewer may watch at once. */
	int maxSubscriptionsPerViewer();

	/**
	 * Tallest picture anyone may broadcast, so an operator whose upload cannot carry 1080p can
	 * say so once instead of asking players nicely.
	 */
	default int maxBroadcastHeight() {
		return 1080;
	}

	/** A policy that allows everything, for tests and single player. */
	static RelayPolicy permissive() {
		return new RelayPolicy() {
			@Override
			public boolean isSameGroup(UUID a, UUID b) {
				return true;
			}

			@Override
			public boolean mayBroadcast(UUID player, boolean groupOnly) {
				return true;
			}

			@Override
			public int maxSubscriptionsPerViewer() {
				return 2;
			}
		};
	}
}

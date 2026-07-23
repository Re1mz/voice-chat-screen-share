package io.github.re1mz.screenshare.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RelaySessionsTest {

	private static final UUID STREAMER = UUID.randomUUID();
	private static final UUID GROUP_MATE = UUID.randomUUID();
	private static final UUID OUTSIDER = UUID.randomUUID();

	/** Only STREAMER and GROUP_MATE share a voice group. */
	private static RelayPolicy groupPolicy(int maxSubscriptions) {
		return new RelayPolicy() {
			@Override
			public boolean isSameGroup(UUID a, UUID b) {
				return Set.of(a, b).equals(Set.of(STREAMER, GROUP_MATE));
			}

			@Override
			public boolean mayBroadcast(UUID player, boolean groupOnly) {
				return true;
			}

			@Override
			public int maxSubscriptionsPerViewer() {
				return maxSubscriptions;
			}
		};
	}

	@Test
	void publicBroadcastIsWatchableByAnyone() {
		RelaySessions sessions = new RelaySessions(groupPolicy(2));
		assertNull(sessions.startBroadcast(STREAMER, false, 1280, 720));

		assertNull(sessions.subscribe(OUTSIDER, STREAMER));
		assertEquals(Set.of(OUTSIDER), sessions.viewersOf(STREAMER));
	}

	@Test
	void groupBroadcastIsHiddenFromOutsiders() {
		RelaySessions sessions = new RelaySessions(groupPolicy(2));
		sessions.startBroadcast(STREAMER, true, 1280, 720);

		assertNotNull(sessions.subscribe(OUTSIDER, STREAMER), "an outsider must be refused");
		assertTrue(sessions.viewersOf(STREAMER).isEmpty());

		assertNull(sessions.subscribe(GROUP_MATE, STREAMER), "a group mate must be allowed");
		assertEquals(Set.of(GROUP_MATE), sessions.viewersOf(STREAMER));
	}

	@Test
	void groupBroadcastIsNotEvenListedToOutsiders() {
		RelaySessions sessions = new RelaySessions(groupPolicy(2));
		sessions.startBroadcast(STREAMER, true, 1280, 720);

		assertTrue(sessions.visibleTo(OUTSIDER).isEmpty(), "an outsider must not learn it exists");

		List<RelaySessions.Broadcast> visible = sessions.visibleTo(GROUP_MATE);
		assertEquals(1, visible.size());
		assertEquals(STREAMER, visible.get(0).streamer());
	}

	@Test
	void ownBroadcastIsNeverListedOrSubscribable() {
		RelaySessions sessions = new RelaySessions(groupPolicy(2));
		sessions.startBroadcast(STREAMER, false, 1280, 720);

		assertNotNull(sessions.subscribe(STREAMER, STREAMER));
		assertTrue(sessions.visibleTo(STREAMER).isEmpty());
	}

	@Test
	void subscriptionCapIsEnforced() {
		RelaySessions sessions = new RelaySessions(groupPolicy(2));
		UUID second = UUID.randomUUID();
		UUID third = UUID.randomUUID();
		sessions.startBroadcast(STREAMER, false, 640, 360);
		sessions.startBroadcast(second, false, 640, 360);
		sessions.startBroadcast(third, false, 640, 360);

		assertNull(sessions.subscribe(OUTSIDER, STREAMER));
		assertNull(sessions.subscribe(OUTSIDER, second));
		assertNotNull(sessions.subscribe(OUTSIDER, third), "the third must be refused");

		// Freeing a slot lets the next one through.
		sessions.unsubscribe(OUTSIDER, STREAMER);
		assertNull(sessions.subscribe(OUTSIDER, third));
	}

	@Test
	void resubscribingDoesNotConsumeAnotherSlot() {
		RelaySessions sessions = new RelaySessions(groupPolicy(1));
		sessions.startBroadcast(STREAMER, false, 640, 360);

		assertNull(sessions.subscribe(OUTSIDER, STREAMER));
		assertNull(sessions.subscribe(OUTSIDER, STREAMER), "watching the same stream twice is a no-op");
	}

	@Test
	void stoppingABroadcastReleasesItsViewers() {
		RelaySessions sessions = new RelaySessions(groupPolicy(2));
		sessions.startBroadcast(STREAMER, false, 640, 360);
		sessions.subscribe(OUTSIDER, STREAMER);

		assertEquals(Set.of(OUTSIDER), sessions.stopBroadcast(STREAMER));
		assertFalse(sessions.isBroadcasting(STREAMER));
		assertTrue(sessions.viewersOf(STREAMER).isEmpty());
		assertTrue(sessions.watching(OUTSIDER).isEmpty(), "the viewer's slot must be freed too");
	}

	@Test
	void disconnectingCleansUpBothDirections() {
		RelaySessions sessions = new RelaySessions(groupPolicy(2));
		UUID other = UUID.randomUUID();
		sessions.startBroadcast(STREAMER, false, 640, 360);
		sessions.startBroadcast(other, false, 640, 360);
		sessions.subscribe(OUTSIDER, STREAMER);
		sessions.subscribe(STREAMER, other);

		// STREAMER was both broadcasting and watching someone else.
		sessions.disconnect(STREAMER);

		assertFalse(sessions.isBroadcasting(STREAMER));
		assertTrue(sessions.viewersOf(other).isEmpty(), "must stop being counted as a viewer");
		assertTrue(sessions.watching(OUTSIDER).isEmpty(), "its own viewers must be released");
	}

	@Test
	void absurdBroadcastSizesAreRefused() {
		RelaySessions sessions = new RelaySessions(groupPolicy(2));

		assertNotNull(sessions.startBroadcast(STREAMER, false, 0, 720));
		assertNotNull(sessions.startBroadcast(STREAMER, false, 1280, -1));
		assertNotNull(sessions.startBroadcast(STREAMER, false, 100_000, 100_000));
		assertFalse(sessions.isBroadcasting(STREAMER));
	}

	@Test
	void broadcastingIsRefusedWhenPolicyForbidsIt() {
		RelayPolicy noBroadcasting = new RelayPolicy() {
			@Override
			public boolean isSameGroup(UUID a, UUID b) {
				return true;
			}

			@Override
			public boolean mayBroadcast(UUID player, boolean groupOnly) {
				return groupOnly;
			}

			@Override
			public int maxSubscriptionsPerViewer() {
				return 2;
			}
		};
		RelaySessions sessions = new RelaySessions(noBroadcasting);

		assertNotNull(sessions.startBroadcast(STREAMER, false, 640, 360), "public must be refused");
		assertNull(sessions.startBroadcast(STREAMER, true, 640, 360), "group must be allowed");
	}
}

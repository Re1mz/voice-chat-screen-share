package io.github.re1mz.screenshare.client;

import io.github.re1mz.screenshare.VoiceChatScreenShare;
import io.github.re1mz.screenshare.client.codec.FrameDecoder;
import io.github.re1mz.screenshare.client.net.ClientRelay;
import io.github.re1mz.screenshare.client.net.RelayClient;
import io.github.re1mz.screenshare.client.render.StreamTexture;
import io.github.re1mz.screenshare.net.StreamPacket;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

/**
 * The broadcasts this player has chosen to watch.
 *
 * <p>Nothing is decoded until somebody asks for it. Watching is always a deliberate act — the
 * relay sends no frames to anyone who has not subscribed, so a crowded server costs a player
 * who is watching nobody exactly nothing.
 */
public final class RemoteBroadcasts {

	/** One watched broadcast: its decoder, its texture, and the frame waiting to be uploaded. */
	/** How a watched broadcast is shown. */
	public enum ViewMode {
		/** As a screen floating in the world, in front of the streamer. */
		HOLOGRAM,
		/** Filling the whole game window. */
		FULLSCREEN,
		/** A small pinned window in a corner. */
		WINDOW
	}

	private static final class View {
		private final FrameDecoder decoder = new FrameDecoder();
		private final StreamTexture texture;
		private final AtomicReference<int[]> pending = new AtomicReference<>();
		private volatile ViewMode mode;
		private int[][] buffers = new int[2][];
		private int nextBuffer;
		private int width;
		private int height;

		View(UUID streamer, ViewMode mode) {
			this.mode = mode;
			texture = new StreamTexture(VoiceChatScreenShare.id("stream_" + streamer.toString().replace('-', '_')));
		}
	}

	private static final Map<UUID, View> views = new ConcurrentHashMap<>();

	private RemoteBroadcasts() {
	}

	public static void register() {
		ClientRelay.addListener(new ClientRelay.Listener() {
			@Override
			public void onFrame(StreamPacket.Frame frame) {
				decode(frame);
			}

			@Override
			public void onBroadcastsChanged() {
				// Drop anything we were watching that has since stopped.
				for (UUID streamer : Set.copyOf(views.keySet())) {
					if (ClientRelay.broadcastOf(streamer) == null) {
						forget(streamer);
					}
				}
			}
		});
	}

	public static Set<UUID> watching() {
		return Set.copyOf(views.keySet());
	}

	/** Streams currently shown in a particular way. */
	public static Set<UUID> watchingIn(ViewMode mode) {
		Set<UUID> result = new java.util.HashSet<>();
		views.forEach((streamer, view) -> {
			if (view.mode == mode) {
				result.add(streamer);
			}
		});
		return result;
	}

	public static boolean isWatching(UUID streamer) {
		return views.containsKey(streamer);
	}

	@Nullable
	public static ViewMode viewMode(UUID streamer) {
		View view = views.get(streamer);
		return view == null ? null : view.mode;
	}

	/** Starts watching as a hologram, or stops if already watching. Used by the head icon. */
	public static void toggle(UUID streamer) {
		if (isWatching(streamer)) {
			unwatch(streamer);
		} else {
			watch(streamer, ViewMode.HOLOGRAM);
		}
	}

	public static void watch(UUID streamer, ViewMode mode) {
		if (ClientRelay.broadcastOf(streamer) == null || !ClientRelay.connect()) {
			return;
		}

		View existing = views.get(streamer);
		if (existing != null) {
			// Already watching — just switch how it is shown, no new subscription needed.
			existing.mode = mode;
			return;
		}

		views.put(streamer, new View(streamer, mode));
		RelayClient client = ClientRelay.client();
		if (client != null) {
			client.subscribe(streamer);
		}
	}

	public static void unwatch(UUID streamer) {
		RelayClient client = ClientRelay.client();
		if (client != null) {
			client.unsubscribe(streamer);
		}
		forget(streamer);
	}

	public static void clear() {
		for (UUID streamer : Set.copyOf(views.keySet())) {
			forget(streamer);
		}
	}

	/**
	 * The texture for a stream, uploading whatever arrived since the last call.
	 *
	 * <p>Render thread only — this is where GPU work happens, and it happens once per frame
	 * per stream rather than once per packet.
	 */
	@Nullable
	public static StreamTexture textureFor(UUID streamer) {
		View view = views.get(streamer);
		if (view == null) {
			return null;
		}

		int[] picture = view.pending.getAndSet(null);
		if (picture != null) {
			view.texture.update(picture, view.width, view.height);
		}
		return view.texture.hasPicture() ? view.texture : null;
	}

	/**
	 * Decoded on the network thread on purpose.
	 *
	 * <p>It costs a couple of milliseconds a frame, and doing it here means a viewer who cannot
	 * keep up stops reading, which pushes back through the socket and makes the relay drop
	 * their frames — exactly the behaviour wanted. Handing it to a queue instead would let that
	 * queue grow without limit and turn into latency nobody asked for.
	 */
	private static void decode(StreamPacket.Frame frame) {
		UUID streamer = frame.streamer();
		if (streamer == null) {
			return;
		}
		View view = views.get(streamer);
		if (view == null) {
			return;
		}

		try {
			boolean changed = view.decoder.apply(new io.github.re1mz.screenshare.client.codec.EncodedFrame(
					frame.frameId(), frame.timestampMillis(), frame.width(), frame.height(),
					frame.keyframe(), frame.tileIndices(), frame.atlasJpeg()));
			if (!changed) {
				return;
			}

			int[] canvas = view.decoder.canvas();
			if (canvas == null) {
				return;
			}

			if (view.width != view.decoder.width() || view.height != view.decoder.height()) {
				view.width = view.decoder.width();
				view.height = view.decoder.height();
				view.buffers = new int[][] {new int[canvas.length], new int[canvas.length]};
				view.nextBuffer = 0;
			}

			int[] target = view.buffers[view.nextBuffer];
			view.nextBuffer ^= 1;
			System.arraycopy(canvas, 0, target, 0, canvas.length);
			view.pending.set(target);
		} catch (IOException e) {
			// A corrupt frame is not worth ending the broadcast over; the next keyframe repairs
			// the picture within a second or two.
			VoiceChatScreenShare.LOGGER.debug("Dropped a bad frame from {}: {}", streamer, e.getMessage());
		}
	}

	private static void forget(UUID streamer) {
		View view = views.remove(streamer);
		if (view != null) {
			// Freeing the texture touches the GPU, so it waits for the render thread.
			net.minecraft.client.Minecraft.getInstance().execute(view.texture::close);
		}
	}
}

package io.github.re1mz.screenshare.client;

import io.github.re1mz.screenshare.VoiceChatScreenShare;
import io.github.re1mz.screenshare.client.capture.CaptureException;
import io.github.re1mz.screenshare.client.capture.CaptureSource;
import io.github.re1mz.screenshare.client.capture.CapturedFrame;
import io.github.re1mz.screenshare.client.capture.ScreenCapture;
import io.github.re1mz.screenshare.client.capture.ScreenCapturer;
import io.github.re1mz.screenshare.client.codec.EncodedFrame;
import io.github.re1mz.screenshare.client.codec.FrameEncoder;
import io.github.re1mz.screenshare.client.net.ClientRelay;
import io.github.re1mz.screenshare.client.net.RelayClient;
import io.github.re1mz.screenshare.net.StreamPacket;
import io.github.re1mz.screenshare.client.PlacementController;
import io.github.re1mz.screenshare.client.CinemaPlacement;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.Nullable;

/**
 * What this player is currently sharing.
 *
 * <p>Capture, encoding and decoding all run on one background thread. None of it may happen on
 * the render thread: a single slow grab there would show up as a stutter in the game, and the
 * whole point of the mod is that sharing your screen does not ruin playing.
 *
 * <p>Frames are pushed through the encoder and back out of a decoder even though nothing is
 * being sent yet. That way the picture on screen is the picture a viewer would receive — if
 * tiling ever goes wrong, it is visible immediately rather than only once two people are
 * involved.
 */
public final class LocalBroadcast {

	/** Latest decoded picture, published for the render thread to upload. */
	public record Picture(int[] argb, int width, int height) {}

	/** How a public broadcast is placed in the world. */
	public enum DisplayMode {
		/** In front of the streamer's eyes, turning with their head. */
		EYE,
		/** Pinned to a fixed spot in the world. */
		CINEMA
	}

	private static volatile DisplayMode displayMode = DisplayMode.EYE;
	private static volatile boolean audioEnabled;

	public static DisplayMode displayMode() {
		return displayMode;
	}

	public static boolean isAudioEnabled() {
		return audioEnabled;
	}

	/** Turns desktop audio on or off, starting or stopping capture at once if already live. */
	public static void setAudioEnabled(boolean enabled) {
		audioEnabled = enabled;
		if (!live.get()) {
			return;
		}
		if (enabled) {
			io.github.re1mz.screenshare.client.audio.AudioBroadcast.start();
		} else {
			io.github.re1mz.screenshare.client.audio.AudioBroadcast.stop();
		}
	}

	public static void setDisplayMode(DisplayMode mode) {
		displayMode = mode;
	}

	public static void toggleDisplayMode() {
		displayMode = displayMode == DisplayMode.EYE ? DisplayMode.CINEMA : DisplayMode.EYE;
	}

	private static final AtomicReference<Picture> latest = new AtomicReference<>();
	private static final AtomicBoolean live = new AtomicBoolean();
	private static final AtomicReference<String> lastError = new AtomicReference<>();
	private static final AtomicReference<UUID[]> viewers = new AtomicReference<>(new UUID[0]);
	/** Set when a viewer arrives, so the capture thread sends them a whole picture at once. */
	private static final AtomicBoolean keyframeWanted = new AtomicBoolean();

	@Nullable
	private static Thread worker;
	private static volatile int targetHeight = 720;
	private static volatile int fps = 30;
	private static volatile boolean groupOnly;
	private static volatile long framesSent;
	private static volatile long bytesSent;

	private LocalBroadcast() {
	}

	public static int targetHeight() {
		return targetHeight;
	}

	public static int fps() {
		return fps;
	}

	/**
	 * Sets the picture size and frame rate. The encoder is built when a broadcast starts, so a
	 * change while live restarts capture to pick it up — brief, and only when the player asked
	 * for it.
	 */
	public static void setQuality(int height, int frameRate) {
		targetHeight = height;
		fps = frameRate;
		if (live.get()) {
			boolean group = groupOnly;
			stop();
			start(group);
		}
	}

	/** Hooks the relay up to this broadcast. Called once, as the client starts. */
	public static void register() {
		ClientRelay.addListener(new ClientRelay.Listener() {
			@Override
			public void onViewerJoined(UUID viewer) {
				// They are staring at nothing until a complete frame arrives, and the next
				// scheduled one could be two seconds away.
				keyframeWanted.set(true);
			}

			@Override
			public void onViewersChanged(UUID streamer, UUID[] watching) {
				viewers.set(watching);
			}

			@Override
			public void onOwnBroadcastStopped() {
				// The server ended our broadcast (we left its group). Stop capturing to match.
				stop();
			}

			@Override
			public void onFailure(String reason) {
				if (live.get()) {
					fail(reason);
				}
			}
		});
	}

	public static boolean isLive() {
		return live.get();
	}

	@Nullable
	public static Picture picture() {
		return latest.get();
	}

	@Nullable
	public static String lastError() {
		return lastError.get();
	}

	public static long framesSent() {
		return framesSent;
	}

	public static long bytesSent() {
		return bytesSent;
	}

	/** Who is currently watching, for the faces under the preview. */
	public static UUID[] viewers() {
		return viewers.get();
	}

	public static boolean isGroupOnly() {
		return groupOnly;
	}

	public static void toggle(boolean toGroup) {
		if (live.get()) {
			stop();
		} else {
			start(toGroup);
		}
	}

	/**
	 * Makes the broadcast be, or not be, the requested kind.
	 *
	 * <p>Public and group are mutually exclusive: asking for the one already live stops it,
	 * asking for the other switches over. This is what the two menu buttons call.
	 */
	public static void request(boolean toGroup) {
		if (live.get()) {
			if (groupOnly == toGroup) {
				stop();
				return;
			}
			stop();
		}
		start(toGroup);
	}

	public static void start(boolean toGroup) {
		if (!live.compareAndSet(false, true)) {
			return;
		}
		lastError.set(null);
		viewers.set(new UUID[0]);
		framesSent = 0;
		bytesSent = 0;
		groupOnly = toGroup;

		// Start with an empty hand-off: buffers from a previous broadcast may be the wrong size,
		// and holding megabytes of last session's screen serves nothing.
		pendingRaw.set(null);
		freeRaw.clear();
		rawAllocated.set(0);

		worker = Thread.ofPlatform()
				.name("screenshare-capture")
				.daemon(true)
				.start(LocalBroadcast::run);

		if (audioEnabled) {
			io.github.re1mz.screenshare.client.audio.AudioBroadcast.start();
		}
	}

	public static void stop() {
		if (!live.compareAndSet(true, false)) {
			return;
		}
		io.github.re1mz.screenshare.client.audio.AudioBroadcast.stop();
		Thread active = worker;
		worker = null;
		if (active != null) {
			active.interrupt();
			// Wait for the worker to finish tearing down before returning. Otherwise switching
			// public to group starts a new broadcast while the old worker's cleanup is still
			// pending, and that cleanup then clears the live flag and stops the relay broadcast
			// the new one just began — so the switch silently fails until clicked twice. The
			// interrupt wakes it out of its frame sleep, so this returns in a millisecond or two.
			try {
				active.join(500);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
		latest.set(null);
	}

	private static void run() {
		try (ScreenCapturer capturer = ScreenCapture.create()) {
			List<CaptureSource> sources = capturer.listSources();
			if (sources.isEmpty()) {
				fail(capturer.isSupported()
						? "No screen found to share"
						: "Sharing your screen is not supported on this system yet");
				return;
			}

			CaptureSource source = sources.get(0);
			capturer.start(source);

			int width = targetHeight * 16 / 9;
			// Sharing works without a relay too — the preview still shows what would go out.
			// That keeps single player and misconfigured servers usable rather than dead.
			RelayClient relay = ClientRelay.connect() ? ClientRelay.client() : null;
			if (relay != null) {
				relay.startBroadcast(groupOnly, width, targetHeight);
			} else {
				VoiceChatScreenShare.LOGGER.info("No relay available, showing a local preview only");
			}
			VoiceChatScreenShare.LOGGER.info("Sharing {} at {}x{}", source.title(), width, targetHeight);
			long frameInterval = 1000L / fps;

			// Grabbing and compressing run on separate threads. Done one after the other, a frame
			// costs the capture time plus the compression time — and JPEG compression grows with
			// resolution, which is why 1080p crawled while 480p did not. Overlapped, a frame costs
			// only the slower of the two.
			Thread encoderThread = Thread.ofPlatform()
					.name("screenshare-encode")
					.daemon(true)
					.start(() -> encodeLoop(width, targetHeight, relay));
			try {
				while (live.get() && !Thread.currentThread().isInterrupted()) {
					long deadline = System.currentTimeMillis() + frameInterval;

					CapturedFrame captured = capturer.grabFrame();
					if (captured != null) {
						publishRaw(captured);
					}

					long remaining = deadline - System.currentTimeMillis();
					if (remaining > 0) {
						Thread.sleep(remaining);
					}
				}
			} finally {
				encoderThread.interrupt();
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (CaptureException e) {
			fail(e.getMessage());
		} catch (Exception e) {
			// Anything unexpected in native code or the encoder ends the broadcast rather than
			// killing the thread silently and leaving a live indicator that never updates.
			VoiceChatScreenShare.LOGGER.error("Screen sharing stopped unexpectedly", e);
			fail("Screen sharing stopped unexpectedly");
		} finally {
			live.set(false);
			latest.set(null);
			viewers.set(new UUID[0]);
			RelayClient relay = ClientRelay.client();
			if (relay != null) {
				relay.stopBroadcast();
			}
		}
	}

	/** A grabbed screen waiting to be compressed, owned by whichever thread holds it. */
	private record RawFrame(int[] argb, int width, int height) {}

	/** The newest grabbed frame the encoder has not taken yet. */
	private static final AtomicReference<RawFrame> pendingRaw = new AtomicReference<>();
	/**
	 * Buffers not currently in use. Ownership passes through here rather than being shared, so
	 * capture never writes into a frame the encoder is still reading. Two is enough: one being
	 * filled, one being compressed.
	 */
	private static final java.util.concurrent.BlockingQueue<int[]> freeRaw =
			new java.util.concurrent.ArrayBlockingQueue<>(2);

	/** How many raw buffers exist, so at most two are ever allocated. */
	private static final java.util.concurrent.atomic.AtomicInteger rawAllocated =
			new java.util.concurrent.atomic.AtomicInteger();

	/** Hands the newest grab to the encoder, dropping it if the encoder is still busy. */
	private static void publishRaw(CapturedFrame captured) {
		int needed = captured.width() * captured.height();
		int[] buffer = freeRaw.poll();
		if (buffer != null && buffer.length != needed) {
			// The screen changed size; the old buffer is the wrong shape now.
			rawAllocated.decrementAndGet();
			buffer = null;
		}
		if (buffer == null) {
			if (rawAllocated.get() >= 2) {
				// Both buffers are in flight, so the encoder is behind. Skipping this grab is
				// exactly right: the next one will be fresher than anything queued.
				return;
			}
			buffer = new int[needed];
			rawAllocated.incrementAndGet();
		}

		System.arraycopy(captured.argb(), 0, buffer, 0, needed);
		RawFrame dropped = pendingRaw.getAndSet(new RawFrame(buffer, captured.width(), captured.height()));
		if (dropped != null) {
			// The encoder never took the previous one; recycle it rather than leak the buffer.
			freeRaw.offer(dropped.argb());
		}
	}

	/** Scales, diffs, compresses and sends, independently of how fast grabbing manages. */
	private static void encodeLoop(int width, int height, @Nullable RelayClient relay) {
		FrameEncoder encoder = new FrameEncoder(width, height);
		// Two preview buffers, used in turn: one is uploaded by the render thread while the next
		// frame is written into the other.
		int[][] preview = {new int[width * height], new int[width * height]};
		int nextPreview = 0;
		StreamPacket.Placement lastPlacement = null;

		try {
			while (live.get() && !Thread.currentThread().isInterrupted()) {
				boolean newViewer = keyframeWanted.compareAndSet(true, false);
				if (newViewer) {
					encoder.requestKeyframe();
				}

				// Tell viewers where the screen is. Sent when it changes, and re-sent to catch a
				// viewer who just arrived, since they missed every earlier update.
				if (relay != null) {
					StreamPacket.Placement current = currentPlacement();
					if (newViewer || !current.equals(lastPlacement)) {
						relay.sendPlacement(current);
						lastPlacement = current;
					}
				}

				RawFrame raw = pendingRaw.getAndSet(null);
				if (raw == null) {
					Thread.sleep(2);
					continue;
				}

				try {
					EncodedFrame encoded = encoder.encode(new CapturedFrame(raw.width(), raw.height(), raw.argb()));
					if (encoded != null) {
						framesSent++;
						bytesSent += encoded.byteSize();

						if (relay != null) {
							// Sender left null: the relay stamps our name on before forwarding.
							relay.sendFrame(new StreamPacket.Frame(
									null, encoded.frameId(), encoded.timestampMillis(),
									encoded.width(), encoded.height(), encoded.keyframe(),
									encoded.tileIndices(), encoded.atlasJpeg()));
						}

						// The preview comes from the scaled pixels the encoder already produced,
						// rather than decoding the JPEG it just wrote.
						int[] scaled = encoder.scaledPixels();
						int[] target = preview[nextPreview];
						nextPreview ^= 1;
						System.arraycopy(scaled, 0, target, 0, Math.min(scaled.length, target.length));
						latest.set(new Picture(target, encoded.width(), encoded.height()));
					}
				} finally {
					freeRaw.offer(raw.argb());
				}
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (Exception e) {
			VoiceChatScreenShare.LOGGER.error("Encoding stopped unexpectedly", e);
			fail("Screen sharing stopped unexpectedly");
		}
	}

	/** The placement packet describing where this streamer's screen is right now. */
	private static StreamPacket.Placement currentPlacement() {
		CinemaPlacement p = PlacementController.placement();
		if (displayMode != DisplayMode.CINEMA || p == null) {
			return new StreamPacket.Placement(null, false, 0, 0, 0, 0, 0, 0);
		}
		return new StreamPacket.Placement(
				null, true, p.pos().x, p.pos().y, p.pos().z, p.scale(), p.yaw(), p.tilt());
	}

	private static void fail(String reason) {
		lastError.set(reason);
		live.set(false);
		VoiceChatScreenShare.LOGGER.warn("Screen sharing stopped: {}", reason);
	}
}

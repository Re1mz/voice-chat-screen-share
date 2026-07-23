package io.github.re1mz.screenshare.net;

import io.github.re1mz.screenshare.VoiceChatScreenShare;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.Nullable;

/**
 * One connected client.
 *
 * <p>Outgoing packets go through a queue drained by a dedicated thread rather than being
 * written where they are produced. Without that, a streamer's thread would block on the
 * slowest viewer's socket, and one person on bad wifi would freeze the broadcast for
 * everybody else.
 *
 * <p>When the queue fills, ordinary frames are dropped. A viewer who cannot keep up should
 * fall behind and recover, not drag the stream down; the next keyframe repairs whatever they
 * missed. Keyframes themselves are never dropped — they are what recovery depends on, so a
 * keyframe clears the backlog and takes its place.
 */
public class RelayConnection {

	private static final int QUEUE_CAPACITY = 64;

	/**
	 * Marks the end of the outbound queue. Identity-compared, never sent: hanging up the
	 * instant a refusal is queued loses the refusal, leaving the player with "disconnected"
	 * instead of the reason why.
	 */
	private static final StreamPacket POISON = new StreamPacket.StopBroadcast();

	private final Socket socket;
	private final BlockingQueue<StreamPacket> outbound = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
	private final AtomicBoolean closed = new AtomicBoolean();

	@Nullable
	private volatile UUID player;
	private volatile long droppedFrames;

	public RelayConnection(Socket socket) {
		this.socket = socket;
	}

	@Nullable
	public UUID player() {
		return player;
	}

	public void bindPlayer(UUID player) {
		this.player = player;
	}

	public boolean isAuthenticated() {
		return player != null;
	}

	public long droppedFrames() {
		return droppedFrames;
	}

	/** Queues a packet. Never blocks; may drop the packet if the client is falling behind. */
	public void send(StreamPacket packet) {
		if (closed.get()) {
			return;
		}
		if (outbound.offer(packet)) {
			return;
		}

		boolean isKeyframe = packet instanceof StreamPacket.Frame frame && frame.keyframe();
		if (!isKeyframe && packet instanceof StreamPacket.Frame) {
			droppedFrames++;
			return;
		}

		// Keyframes and control packets matter more than the backlog they are stuck behind.
		outbound.clear();
		droppedFrames += QUEUE_CAPACITY;
		outbound.offer(packet);
	}

	/**
	 * Queues a final packet and hangs up once it has actually gone out.
	 *
	 * <p>Used for refusals, where the explanation is the whole point of the exchange.
	 */
	public void sendAndClose(StreamPacket packet) {
		send(packet);
		outbound.offer(POISON);
	}

	/** Drains the outbound queue until the connection closes. Runs on its own thread. */
	public void writeLoop() {
		try (OutputStream out = new BufferedOutputStream(socket.getOutputStream())) {
			while (!closed.get()) {
				StreamPacket packet = outbound.take();
				if (packet == POISON) {
					out.flush();
					break;
				}
				PacketCodec.write(out, packet);
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (IOException e) {
			// The client went away. Nothing to do but stop.
		} finally {
			close();
		}
	}

	/** Reads packets until the connection closes, handing each to {@code handler}. */
	public void readLoop(PacketHandler handler) {
		try (InputStream in = new BufferedInputStream(socket.getInputStream())) {
			StreamPacket packet;
			while (!closed.get() && (packet = PacketCodec.read(in)) != null) {
				handler.handle(this, packet);
			}
		} catch (IOException e) {
			// A malformed packet is grounds for hanging up, not for trusting the rest of the
			// stream. Logged quietly: a hostile client could otherwise flood the server log.
			VoiceChatScreenShare.LOGGER.debug("Relay connection dropped: {}", e.getMessage());
		} finally {
			close();
		}
	}

	public void close() {
		if (!closed.compareAndSet(false, true)) {
			return;
		}
		// Unblock the writer thread, which is otherwise parked on take().
		outbound.offer(POISON);
		try {
			socket.close();
		} catch (IOException ignored) {
			// Already gone.
		}
	}

	public boolean isClosed() {
		return closed.get();
	}

	@FunctionalInterface
	public interface PacketHandler {
		void handle(RelayConnection connection, StreamPacket packet);
	}
}

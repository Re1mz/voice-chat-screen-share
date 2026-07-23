package io.github.re1mz.screenshare.client.net;

import io.github.re1mz.screenshare.VoiceChatScreenShare;
import io.github.re1mz.screenshare.net.PacketCodec;
import io.github.re1mz.screenshare.net.Protocol;
import io.github.re1mz.screenshare.net.StreamPacket;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.Nullable;

/**
 * The client's end of the relay connection.
 *
 * <p>Sends on a queue drained by its own thread, for the same reason the server does: encoding
 * runs on the capture thread, and it must never sit waiting on a socket. If the network cannot
 * keep up, frames are dropped here rather than allowed to pile up into ever-growing latency —
 * a viewer would rather see the present slightly torn than the past intact.
 */
public class RelayClient implements AutoCloseable {

	private static final int QUEUE_CAPACITY = 32;
	private static final int CONNECT_TIMEOUT_MILLIS = 5000;

	/** Called on the reader thread, never on the game thread. */
	public interface Listener {
		void onConnected();

		void onPacket(StreamPacket packet);

		void onDisconnected(@Nullable String reason);
	}

	private final Listener listener;
	private final BlockingQueue<StreamPacket> outbound = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
	private final AtomicBoolean closed = new AtomicBoolean();

	@Nullable
	private Socket socket;
	private volatile boolean connected;
	private volatile long droppedFrames;

	public RelayClient(Listener listener) {
		this.listener = listener;
	}

	public boolean isConnected() {
		return connected;
	}

	public long droppedFrames() {
		return droppedFrames;
	}

	/**
	 * Connects and greets the relay. Returns once the socket is open; the handshake completes
	 * on the reader thread, and {@link Listener#onConnected()} fires when the relay accepts us.
	 */
	public void connect(String host, int port, UUID player, UUID secret) throws IOException {
		if (socket != null) {
			throw new IllegalStateException("Already connected");
		}

		Socket connecting = new Socket();
		connecting.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MILLIS);
		connecting.setTcpNoDelay(true);
		socket = connecting;

		Thread.ofVirtual().name("screenshare-relay-writer").start(this::writeLoop);
		Thread.ofVirtual().name("screenshare-relay-reader").start(this::readLoop);

		send(new StreamPacket.Hello(Protocol.VERSION, player, secret));
	}

	public void startBroadcast(boolean groupOnly, int width, int height) {
		send(new StreamPacket.StartBroadcast(groupOnly, width, height));
	}

	public void stopBroadcast() {
		send(new StreamPacket.StopBroadcast());
	}

	public void subscribe(UUID streamer) {
		send(new StreamPacket.Subscribe(streamer));
	}

	public void unsubscribe(UUID streamer) {
		send(new StreamPacket.Unsubscribe(streamer));
	}

	/** Queues a frame. Frames are dropped rather than queued without limit when behind. */
	public void sendFrame(StreamPacket.Frame frame) {
		send(frame);
	}

	public void sendPlacement(StreamPacket.Placement placement) {
		send(placement);
	}

	public void sendAudio(StreamPacket.Audio audio) {
		send(audio);
	}

	private void send(StreamPacket packet) {
		if (closed.get()) {
			return;
		}
		if (outbound.offer(packet)) {
			return;
		}

		if (packet instanceof StreamPacket.Frame frame && !frame.keyframe()) {
			droppedFrames++;
			return;
		}
		// Keyframes and control packets are worth more than the backlog ahead of them.
		outbound.clear();
		droppedFrames += QUEUE_CAPACITY;
		outbound.offer(packet);
	}

	private void writeLoop() {
		Socket active = socket;
		if (active == null) {
			return;
		}
		try (OutputStream out = new BufferedOutputStream(active.getOutputStream())) {
			while (!closed.get()) {
				PacketCodec.write(out, outbound.take());
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (IOException e) {
			disconnect("Connection lost while sending");
		}
	}

	private void readLoop() {
		Socket active = socket;
		if (active == null) {
			return;
		}
		String reason = null;
		try (InputStream in = new BufferedInputStream(active.getInputStream())) {
			StreamPacket packet;
			while (!closed.get() && (packet = PacketCodec.read(in)) != null) {
				switch (packet) {
					case StreamPacket.Welcome ignored -> {
						connected = true;
						listener.onConnected();
					}
					case StreamPacket.Failure failure -> {
						// The relay explains why before hanging up; keep it for the player.
						reason = failure.reason();
						listener.onPacket(packet);
					}
					default -> listener.onPacket(packet);
				}
			}
		} catch (IOException e) {
			reason = e.getMessage();
			VoiceChatScreenShare.LOGGER.debug("Relay read failed: {}", e.getMessage());
		} finally {
			disconnect(reason);
		}
	}

	private void disconnect(@Nullable String reason) {
		if (closed.compareAndSet(false, true)) {
			connected = false;
			closeSocket();
			listener.onDisconnected(reason);
		}
	}

	@Override
	public void close() {
		if (closed.compareAndSet(false, true)) {
			connected = false;
			closeSocket();
		}
	}

	private void closeSocket() {
		// Wake the writer thread, which is otherwise parked waiting for something to send.
		outbound.offer(new StreamPacket.StopBroadcast());
		try {
			if (socket != null) {
				socket.close();
			}
		} catch (IOException ignored) {
			// Already gone.
		}
	}
}

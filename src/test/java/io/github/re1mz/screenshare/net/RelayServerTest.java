package io.github.re1mz.screenshare.net;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * End to end over real sockets. Slower than testing the pieces separately, and worth it: this
 * is the only check that a frame actually reaches a viewer rather than each half working alone.
 */
@Timeout(15)
class RelayServerTest {

	private RelayServer server;

	/** A client, driven by hand so the test does not depend on client-side code. */
	private final class TestClient implements AutoCloseable {
		private final Socket socket;
		private final InputStream in;
		private final OutputStream out;

		TestClient() throws IOException {
			socket = new Socket();
			socket.connect(new InetSocketAddress("127.0.0.1", server.port()), 5000);
			socket.setSoTimeout(10000);
			socket.setTcpNoDelay(true);
			in = new BufferedInputStream(socket.getInputStream());
			out = new BufferedOutputStream(socket.getOutputStream());
		}

		void send(StreamPacket packet) throws IOException {
			PacketCodec.write(out, packet);
		}

		StreamPacket receive() throws IOException {
			StreamPacket packet = PacketCodec.read(in);
			if (packet == null) {
				throw new IOException("Relay closed the connection");
			}
			return packet;
		}

		/** Skips ahead to the first packet of the wanted type, ignoring chatter before it. */
		<T extends StreamPacket> T receive(Class<T> type) throws IOException {
			for (int i = 0; i < 10; i++) {
				StreamPacket packet = receive();
				if (type.isInstance(packet)) {
					return type.cast(packet);
				}
			}
			throw new IOException("Never saw a " + type.getSimpleName());
		}

		@Override
		public void close() throws IOException {
			socket.close();
		}
	}

	@BeforeEach
	void startRelay() throws IOException {
		server = new RelayServer(RelayPolicy.permissive());
		server.start(0);
	}

	@AfterEach
	void stopRelay() {
		server.stop();
	}

	private TestClient join(UUID player) throws IOException {
		UUID secret = server.issueSecret(player);
		TestClient client = new TestClient();
		client.send(new StreamPacket.Hello(Protocol.VERSION, player, secret));
		client.receive(StreamPacket.Welcome.class);
		return client;
	}

	@Test
	void aFrameTravelsFromStreamerToViewer() throws IOException {
		UUID streamerId = UUID.randomUUID();
		UUID viewerId = UUID.randomUUID();

		try (TestClient streamer = join(streamerId); TestClient viewer = join(viewerId)) {
			streamer.send(new StreamPacket.StartBroadcast(false, 1280, 720));

			StreamPacket.BroadcastStarted announced = viewer.receive(StreamPacket.BroadcastStarted.class);
			assertEquals(streamerId, announced.streamer());
			assertEquals(1280, announced.width());

			viewer.send(new StreamPacket.Subscribe(streamerId));
			// The relay tells the streamer someone arrived, which is what triggers a keyframe.
			streamer.receive(StreamPacket.Subscribe.class);

			int[] tiles = {0, 1, 2};
			byte[] jpeg = {1, 2, 3, 4, 5};
			streamer.send(new StreamPacket.Frame(null, 7, 99L, 1280, 720, true, tiles, jpeg));

			StreamPacket.Frame received = viewer.receive(StreamPacket.Frame.class);
			assertEquals(streamerId, received.streamer(), "the relay must label the sender");
			assertEquals(7, received.frameId());
			assertArrayEquals(tiles, received.tileIndices());
			assertArrayEquals(jpeg, received.atlasJpeg());
		}
	}

	@Test
	void streamerLearnsWhoIsWatching() throws IOException {
		UUID streamerId = UUID.randomUUID();
		UUID viewerId = UUID.randomUUID();

		try (TestClient streamer = join(streamerId); TestClient viewer = join(viewerId)) {
			streamer.send(new StreamPacket.StartBroadcast(false, 640, 360));
			viewer.receive(StreamPacket.BroadcastStarted.class);
			viewer.send(new StreamPacket.Subscribe(streamerId));

			StreamPacket.ViewerUpdate update = streamer.receive(StreamPacket.ViewerUpdate.class);
			assertArrayEquals(new UUID[] {viewerId}, update.viewers());
		}
	}

	@Test
	void aWrongSecretIsRefused() throws IOException {
		UUID player = UUID.randomUUID();
		server.issueSecret(player);

		try (TestClient impostor = new TestClient()) {
			impostor.send(new StreamPacket.Hello(Protocol.VERSION, player, UUID.randomUUID()));
			assertInstanceOf(StreamPacket.Failure.class, impostor.receive());
		}
	}

	@Test
	void anUnknownPlayerIsRefused() throws IOException {
		try (TestClient stranger = new TestClient()) {
			stranger.send(new StreamPacket.Hello(Protocol.VERSION, UUID.randomUUID(), UUID.randomUUID()));
			assertInstanceOf(StreamPacket.Failure.class, stranger.receive());
		}
	}

	@Test
	void aMismatchedProtocolVersionIsRefused() throws IOException {
		UUID player = UUID.randomUUID();
		UUID secret = server.issueSecret(player);

		try (TestClient client = new TestClient()) {
			client.send(new StreamPacket.Hello(Protocol.VERSION + 1000, player, secret));
			assertInstanceOf(StreamPacket.Failure.class, client.receive());
		}
	}

	@Test
	void actingBeforeSayingHelloIsRefused() throws IOException {
		try (TestClient client = new TestClient()) {
			client.send(new StreamPacket.Subscribe(UUID.randomUUID()));
			assertInstanceOf(StreamPacket.Failure.class, client.receive());
		}
	}

	@Test
	void framesGoNowhereWhenNobodyIsWatching() throws IOException {
		UUID streamerId = UUID.randomUUID();
		UUID otherId = UUID.randomUUID();

		try (TestClient streamer = join(streamerId); TestClient other = join(otherId)) {
			streamer.send(new StreamPacket.StartBroadcast(false, 640, 360));
			other.receive(StreamPacket.BroadcastStarted.class);

			// Never subscribed, so this must not arrive.
			streamer.send(new StreamPacket.Frame(null, 1, 0L, 640, 360, true, new int[] {0}, new byte[] {9}));
			streamer.send(new StreamPacket.StopBroadcast());

			assertInstanceOf(StreamPacket.BroadcastStopped.class, other.receive(),
					"the next packet must be the stop, with no frame in between");
		}
	}

	@Test
	void viewersAreToldWhenABroadcastEnds() throws IOException {
		UUID streamerId = UUID.randomUUID();
		UUID viewerId = UUID.randomUUID();

		try (TestClient streamer = join(streamerId); TestClient viewer = join(viewerId)) {
			streamer.send(new StreamPacket.StartBroadcast(false, 640, 360));
			viewer.receive(StreamPacket.BroadcastStarted.class);
			viewer.send(new StreamPacket.Subscribe(streamerId));
			streamer.receive(StreamPacket.Subscribe.class);

			streamer.send(new StreamPacket.StopBroadcast());
			assertEquals(streamerId, viewer.receive(StreamPacket.BroadcastStopped.class).streamer());
		}
	}

	@Test
	void aLateViewerIsToldWhatIsAlreadyRunning() throws IOException {
		UUID streamerId = UUID.randomUUID();

		try (TestClient streamer = join(streamerId)) {
			streamer.send(new StreamPacket.StartBroadcast(false, 1920, 1080));
			// Wait until the relay has registered it before the second client arrives.
			assertTrue(waitForBroadcast(streamerId));

			try (TestClient latecomer = join(UUID.randomUUID())) {
				StreamPacket.BroadcastStarted announced =
						latecomer.receive(StreamPacket.BroadcastStarted.class);
				assertEquals(streamerId, announced.streamer());
				assertEquals(1920, announced.width());
			}
		}
	}

	private boolean waitForBroadcast(UUID streamer) {
		for (int i = 0; i < 100; i++) {
			if (server.sessions().isBroadcasting(streamer)) {
				return true;
			}
			try {
				Thread.sleep(20);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return false;
			}
		}
		return false;
	}
}

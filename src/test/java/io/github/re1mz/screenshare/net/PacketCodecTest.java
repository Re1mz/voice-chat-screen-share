package io.github.re1mz.screenshare.net;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PacketCodecTest {

	private static StreamPacket roundTrip(StreamPacket packet) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		PacketCodec.write(bytes, packet);
		return PacketCodec.read(new ByteArrayInputStream(bytes.toByteArray()));
	}

	@Test
	void helloSurvivesRoundTrip() throws IOException {
		UUID player = UUID.randomUUID();
		UUID secret = UUID.randomUUID();

		StreamPacket.Hello result = assertInstanceOf(StreamPacket.Hello.class,
				roundTrip(new StreamPacket.Hello(Protocol.VERSION, player, secret)));

		assertEquals(Protocol.VERSION, result.protocolVersion());
		assertEquals(player, result.player());
		assertEquals(secret, result.secret());
	}

	@Test
	void controlPacketsSurviveRoundTrip() throws IOException {
		UUID streamer = UUID.randomUUID();

		var started = assertInstanceOf(StreamPacket.BroadcastStarted.class,
				roundTrip(new StreamPacket.BroadcastStarted(streamer, true, 1280, 720)));
		assertEquals(streamer, started.streamer());
		assertEquals(true, started.groupOnly());
		assertEquals(1280, started.width());
		assertEquals(720, started.height());

		assertInstanceOf(StreamPacket.StopBroadcast.class, roundTrip(new StreamPacket.StopBroadcast()));

		var subscribe = assertInstanceOf(StreamPacket.Subscribe.class,
				roundTrip(new StreamPacket.Subscribe(streamer)));
		assertEquals(streamer, subscribe.streamer());

		var failure = assertInstanceOf(StreamPacket.Failure.class,
				roundTrip(new StreamPacket.Failure("no room for another broadcast")));
		assertEquals("no room for another broadcast", failure.reason());
	}

	@Test
	void viewerListSurvivesRoundTrip() throws IOException {
		UUID streamer = UUID.randomUUID();
		UUID[] viewers = {UUID.randomUUID(), UUID.randomUUID()};

		var result = assertInstanceOf(StreamPacket.ViewerUpdate.class,
				roundTrip(new StreamPacket.ViewerUpdate(streamer, viewers)));

		assertEquals(streamer, result.streamer());
		assertArrayEquals(viewers, result.viewers());
	}

	@Test
	void frameSurvivesRoundTrip() throws IOException {
		UUID streamer = UUID.randomUUID();
		int[] tiles = {0, 5, 240, 509};
		byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, 1, 2, 3, (byte) 0xFF, (byte) 0xD9};

		var result = assertInstanceOf(StreamPacket.Frame.class,
				roundTrip(new StreamPacket.Frame(streamer, 42, 1234567L, 1920, 1080, true, tiles, jpeg)));

		assertEquals(streamer, result.streamer());
		assertEquals(42, result.frameId());
		assertEquals(1234567L, result.timestampMillis());
		assertEquals(1920, result.width());
		assertEquals(1080, result.height());
		assertEquals(true, result.keyframe());
		assertArrayEquals(tiles, result.tileIndices());
		assertArrayEquals(jpeg, result.atlasJpeg());
	}

	@Test
	void frameFromStreamerHasNoSenderYet() throws IOException {
		// A streamer does not label its own frames; the relay fills the name in when forwarding.
		var result = assertInstanceOf(StreamPacket.Frame.class,
				roundTrip(new StreamPacket.Frame(null, 1, 0L, 640, 360, false, new int[0], new byte[0])));

		assertNull(result.streamer());
	}

	@Test
	void endOfStreamReadsAsNullRatherThanFailing() throws IOException {
		assertNull(PacketCodec.read(new ByteArrayInputStream(new byte[0])));
	}

	@Test
	void hugeClaimedLengthIsRefusedBeforeAllocating() {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		DataOutputStream out = new DataOutputStream(bytes);
		assertThrows(IOException.class, () -> {
			out.writeInt(Integer.MAX_VALUE);
			PacketCodec.read(new ByteArrayInputStream(bytes.toByteArray()));
		});
	}

	@Test
	void negativeLengthIsRefused() {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		DataOutputStream out = new DataOutputStream(bytes);
		assertThrows(IOException.class, () -> {
			out.writeInt(-1);
			PacketCodec.read(new ByteArrayInputStream(bytes.toByteArray()));
		});
	}

	@Test
	void frameClaimingAbsurdTileCountIsRefused() {
		// The length is honest, the tile count inside it is not: a small packet that would
		// have us allocate an enormous array.
		assertThrows(IOException.class, () -> {
			ByteArrayOutputStream body = new ByteArrayOutputStream();
			DataOutputStream data = new DataOutputStream(body);
			data.writeByte(11); // FRAME
			data.writeBoolean(false);
			data.writeInt(0);
			data.writeLong(0L);
			data.writeInt(1920);
			data.writeInt(1080);
			data.writeBoolean(false);
			data.writeInt(Integer.MAX_VALUE);

			ByteArrayOutputStream framed = new ByteArrayOutputStream();
			DataOutputStream out = new DataOutputStream(framed);
			out.writeInt(body.size());
			out.write(body.toByteArray());

			PacketCodec.read(new ByteArrayInputStream(framed.toByteArray()));
		});
	}

	@Test
	void unknownPacketTypeIsRefused() {
		assertThrows(IOException.class, () -> {
			ByteArrayOutputStream framed = new ByteArrayOutputStream();
			DataOutputStream out = new DataOutputStream(framed);
			out.writeInt(1);
			out.writeByte(99);
			PacketCodec.read(new ByteArrayInputStream(framed.toByteArray()));
		});
	}
}

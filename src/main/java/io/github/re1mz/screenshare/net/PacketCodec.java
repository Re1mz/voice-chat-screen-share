package io.github.re1mz.screenshare.net;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * Reads and writes packets on a stream.
 *
 * <p>Each packet goes out as a length, a type byte, then its fields, so a reader always knows
 * how much to expect before it starts. Every length read back off the wire is checked against
 * {@link Protocol} limits before anything is allocated, because those numbers come from
 * whoever is on the other end and may be hostile.
 */
public final class PacketCodec {

	private static final byte HELLO = 1;
	private static final byte START_BROADCAST = 2;
	private static final byte STOP_BROADCAST = 3;
	private static final byte SUBSCRIBE = 4;
	private static final byte UNSUBSCRIBE = 5;
	private static final byte WELCOME = 6;
	private static final byte BROADCAST_STARTED = 7;
	private static final byte BROADCAST_STOPPED = 8;
	private static final byte VIEWER_UPDATE = 9;
	private static final byte FAILURE = 10;
	private static final byte FRAME = 11;
	private static final byte PLACEMENT = 12;
	private static final byte AUDIO = 13;

	private PacketCodec() {
	}

	public static void write(OutputStream out, StreamPacket packet) throws IOException {
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		DataOutputStream data = new DataOutputStream(body);

		switch (packet) {
			case StreamPacket.Hello p -> {
				data.writeByte(HELLO);
				data.writeInt(p.protocolVersion());
				writeUuid(data, p.player());
				writeUuid(data, p.secret());
			}
			case StreamPacket.StartBroadcast p -> {
				data.writeByte(START_BROADCAST);
				data.writeBoolean(p.groupOnly());
				data.writeInt(p.width());
				data.writeInt(p.height());
			}
			case StreamPacket.StopBroadcast ignored -> data.writeByte(STOP_BROADCAST);
			case StreamPacket.Subscribe p -> {
				data.writeByte(SUBSCRIBE);
				writeUuid(data, p.streamer());
			}
			case StreamPacket.Unsubscribe p -> {
				data.writeByte(UNSUBSCRIBE);
				writeUuid(data, p.streamer());
			}
			case StreamPacket.Welcome p -> {
				data.writeByte(WELCOME);
				data.writeInt(p.protocolVersion());
			}
			case StreamPacket.BroadcastStarted p -> {
				data.writeByte(BROADCAST_STARTED);
				writeUuid(data, p.streamer());
				data.writeBoolean(p.groupOnly());
				data.writeInt(p.width());
				data.writeInt(p.height());
			}
			case StreamPacket.BroadcastStopped p -> {
				data.writeByte(BROADCAST_STOPPED);
				writeUuid(data, p.streamer());
			}
			case StreamPacket.ViewerUpdate p -> {
				data.writeByte(VIEWER_UPDATE);
				writeUuid(data, p.streamer());
				data.writeInt(p.viewers().length);
				for (UUID viewer : p.viewers()) {
					writeUuid(data, viewer);
				}
			}
			case StreamPacket.Failure p -> {
				data.writeByte(FAILURE);
				data.writeUTF(p.reason());
			}
			case StreamPacket.Frame p -> {
				data.writeByte(FRAME);
				writeNullableUuid(data, p.streamer());
				data.writeInt(p.frameId());
				data.writeLong(p.timestampMillis());
				data.writeInt(p.width());
				data.writeInt(p.height());
				data.writeBoolean(p.keyframe());
				data.writeInt(p.tileIndices().length);
				for (int tile : p.tileIndices()) {
					data.writeInt(tile);
				}
				data.writeInt(p.atlasJpeg().length);
				data.write(p.atlasJpeg());
			}
			case StreamPacket.Placement p -> {
				data.writeByte(PLACEMENT);
				writeNullableUuid(data, p.streamer());
				data.writeBoolean(p.cinema());
				data.writeDouble(p.x());
				data.writeDouble(p.y());
				data.writeDouble(p.z());
				data.writeFloat(p.scale());
				data.writeFloat(p.yaw());
				data.writeFloat(p.tilt());
			}
			case StreamPacket.Audio p -> {
				data.writeByte(AUDIO);
				writeNullableUuid(data, p.streamer());
				data.writeInt(p.sequence());
				data.writeInt(p.opus().length);
				data.write(p.opus());
			}
		}
		data.flush();

		byte[] bytes = body.toByteArray();
		if (bytes.length > Protocol.MAX_PACKET_BYTES) {
			throw new IOException("Refusing to send a " + bytes.length + " byte packet");
		}

		DataOutputStream framed = new DataOutputStream(out);
		framed.writeInt(bytes.length);
		framed.write(bytes);
		framed.flush();
	}

	/** Reads one packet, blocking until it arrives. Returns null at a clean end of stream. */
	@Nullable
	public static StreamPacket read(InputStream in) throws IOException {
		DataInputStream framed = new DataInputStream(in);

		int length;
		try {
			length = framed.readInt();
		} catch (EOFException e) {
			return null;
		}
		if (length <= 0 || length > Protocol.MAX_PACKET_BYTES) {
			throw new IOException("Packet claims to be " + length + " bytes, refusing");
		}

		byte[] bytes = new byte[length];
		framed.readFully(bytes);
		DataInputStream data = new DataInputStream(new java.io.ByteArrayInputStream(bytes));

		byte type = data.readByte();
		return switch (type) {
			case HELLO -> new StreamPacket.Hello(data.readInt(), readUuid(data), readUuid(data));
			case START_BROADCAST ->
					new StreamPacket.StartBroadcast(data.readBoolean(), data.readInt(), data.readInt());
			case STOP_BROADCAST -> new StreamPacket.StopBroadcast();
			case SUBSCRIBE -> new StreamPacket.Subscribe(readUuid(data));
			case UNSUBSCRIBE -> new StreamPacket.Unsubscribe(readUuid(data));
			case WELCOME -> new StreamPacket.Welcome(data.readInt());
			case BROADCAST_STARTED -> new StreamPacket.BroadcastStarted(
					readUuid(data), data.readBoolean(), data.readInt(), data.readInt());
			case BROADCAST_STOPPED -> new StreamPacket.BroadcastStopped(readUuid(data));
			case VIEWER_UPDATE -> readViewerUpdate(data);
			case FAILURE -> new StreamPacket.Failure(data.readUTF());
			case FRAME -> readFrame(data);
			case PLACEMENT -> new StreamPacket.Placement(
					readNullableUuid(data), data.readBoolean(),
					data.readDouble(), data.readDouble(), data.readDouble(),
					data.readFloat(), data.readFloat(), data.readFloat());
			case AUDIO -> readAudio(data);
			default -> throw new IOException("Unknown packet type " + type);
		};
	}

	private static StreamPacket readViewerUpdate(DataInputStream data) throws IOException {
		UUID streamer = readUuid(data);
		int count = data.readInt();
		// A viewer list can never be longer than the tile ceiling; anything larger is nonsense
		// and would only be there to make us allocate.
		if (count < 0 || count > Protocol.MAX_TILES) {
			throw new IOException("Viewer list claims " + count + " entries");
		}
		UUID[] viewers = new UUID[count];
		for (int i = 0; i < count; i++) {
			viewers[i] = readUuid(data);
		}
		return new StreamPacket.ViewerUpdate(streamer, viewers);
	}

	private static StreamPacket readFrame(DataInputStream data) throws IOException {
		UUID streamer = readNullableUuid(data);
		int frameId = data.readInt();
		long timestamp = data.readLong();
		int width = data.readInt();
		int height = data.readInt();
		boolean keyframe = data.readBoolean();

		int tileCount = data.readInt();
		if (tileCount < 0 || tileCount > Protocol.MAX_TILES) {
			throw new IOException("Frame claims " + tileCount + " tiles");
		}
		int[] tiles = new int[tileCount];
		for (int i = 0; i < tileCount; i++) {
			tiles[i] = data.readInt();
		}

		int jpegLength = data.readInt();
		if (jpegLength < 0 || jpegLength > Protocol.MAX_PACKET_BYTES) {
			throw new IOException("Frame claims a " + jpegLength + " byte image");
		}
		byte[] jpeg = new byte[jpegLength];
		data.readFully(jpeg);

		return new StreamPacket.Frame(streamer, frameId, timestamp, width, height, keyframe, tiles, jpeg);
	}

	private static StreamPacket readAudio(DataInputStream data) throws IOException {
		UUID streamer = readNullableUuid(data);
		int sequence = data.readInt();
		int length = data.readInt();
		// An Opus frame is well under a kilobyte; anything large is a corrupt or hostile packet.
		if (length < 0 || length > 8192) {
			throw new IOException("Audio frame claims " + length + " bytes");
		}
		byte[] opus = new byte[length];
		data.readFully(opus);
		return new StreamPacket.Audio(streamer, sequence, opus);
	}

	private static void writeUuid(DataOutputStream out, UUID uuid) throws IOException {
		out.writeLong(uuid.getMostSignificantBits());
		out.writeLong(uuid.getLeastSignificantBits());
	}

	private static UUID readUuid(DataInputStream in) throws IOException {
		return new UUID(in.readLong(), in.readLong());
	}

	private static void writeNullableUuid(DataOutputStream out, @Nullable UUID uuid) throws IOException {
		out.writeBoolean(uuid != null);
		if (uuid != null) {
			writeUuid(out, uuid);
		}
	}

	@Nullable
	private static UUID readNullableUuid(DataInputStream in) throws IOException {
		return in.readBoolean() ? readUuid(in) : null;
	}
}

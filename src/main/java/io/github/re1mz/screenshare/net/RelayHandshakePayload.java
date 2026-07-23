package io.github.re1mz.screenshare.net;

import io.github.re1mz.screenshare.VoiceChatScreenShare;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Sent to a player as they join, over the ordinary game connection, telling them where the
 * relay is and handing them the secret that proves who they are.
 *
 * <p>This is the only part of the mod that rides the Minecraft connection, and it is a few
 * dozen bytes once per join. Everything heavy goes over the relay socket instead.
 *
 * <p>{@code host} is usually empty, meaning "the address you already connected to". Operators
 * only need to fill it in when the relay lives somewhere else, which is why it is a plain
 * string rather than something the client has to guess.
 */
public record RelayHandshakePayload(String host, int port, UUID secret) implements CustomPacketPayload {

	public static final CustomPacketPayload.Type<RelayHandshakePayload> TYPE =
			new CustomPacketPayload.Type<>(VoiceChatScreenShare.id("relay_handshake"));

	public static final StreamCodec<RegistryFriendlyByteBuf, RelayHandshakePayload> CODEC = StreamCodec.of(
			(buffer, payload) -> {
				buffer.writeUtf(payload.host());
				buffer.writeVarInt(payload.port());
				buffer.writeUUID(payload.secret());
			},
			buffer -> new RelayHandshakePayload(buffer.readUtf(), buffer.readVarInt(), buffer.readUUID()));

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}

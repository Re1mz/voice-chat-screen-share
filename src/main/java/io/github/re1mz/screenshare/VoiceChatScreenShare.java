package io.github.re1mz.screenshare;

import io.github.re1mz.screenshare.net.RelayHandshakePayload;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class VoiceChatScreenShare implements ModInitializer {
	public static final String MOD_ID = "voice-chat-screen-share";

	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		// Registered on both sides: the server sends this payload, the client reads it, and
		// both need to agree on its shape before anyone connects.
		PayloadTypeRegistry.clientboundPlay().register(RelayHandshakePayload.TYPE, RelayHandshakePayload.CODEC);

		ScreenShareServer.register();
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}

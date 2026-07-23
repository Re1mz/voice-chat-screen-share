package io.github.re1mz.screenshare;

import io.github.re1mz.screenshare.net.Protocol;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Operator settings, read from {@code config/voice-chat-screen-share.properties}.
 *
 * <p>Deliberately small and plain text. Server owners edit this over SSH on a machine with no
 * graphical editor, and the answer to "how do I stop people sharing their screen" needs to be
 * one obvious line rather than a menu somewhere in the game.
 */
public record ServerConfig(
		boolean enabled,
		boolean groupBroadcastsOnly,
		int port,
		String publicHost,
		int maxHeight,
		int maxSubscriptionsPerViewer) {

	public static ServerConfig defaults() {
		return new ServerConfig(true, false, Protocol.DEFAULT_PORT, "", 1080, 2);
	}

	public static ServerConfig load(Path configDirectory) {
		Path file = configDirectory.resolve("voice-chat-screen-share.properties");
		ServerConfig defaults = defaults();

		if (!Files.exists(file)) {
			save(file, defaults);
			return defaults;
		}

		Properties properties = new Properties();
		try (Reader reader = Files.newBufferedReader(file)) {
			properties.load(reader);
		} catch (IOException e) {
			VoiceChatScreenShare.LOGGER.error("Could not read {}, using defaults: {}", file, e.getMessage());
			return defaults;
		}

		return new ServerConfig(
				bool(properties, "enabled", defaults.enabled()),
				bool(properties, "group-broadcasts-only", defaults.groupBroadcastsOnly()),
				integer(properties, "port", defaults.port()),
				properties.getProperty("public-host", defaults.publicHost()).trim(),
				integer(properties, "max-height", defaults.maxHeight()),
				integer(properties, "max-subscriptions-per-viewer", defaults.maxSubscriptionsPerViewer()));
	}

	private static void save(Path file, ServerConfig config) {
		String contents = """
				# Voice Chat Screen Share

				# Turn the whole mod off. Players keep the mod installed; nothing can be shared.
				enabled=%b

				# Only allow broadcasting to a voice chat group, never to the whole server.
				# Worth considering on public servers: a group is people you chose to talk to.
				group-broadcasts-only=%b

				# Port for the relay that carries video. Must be open, like the voice chat port.
				port=%d

				# Address players should connect to. Leave empty to use the one they joined on,
				# which is right unless the relay runs on a different machine.
				public-host=%s

				# Largest picture height a player may broadcast: 480, 720 or 1080.
				# Lower this if the server's upload cannot keep up.
				max-height=%d

				# How many broadcasts one player may watch at the same time.
				max-subscriptions-per-viewer=%d
				""".formatted(
				config.enabled(), config.groupBroadcastsOnly(), config.port(),
				config.publicHost(), config.maxHeight(), config.maxSubscriptionsPerViewer());

		try {
			Files.createDirectories(file.getParent());
			try (Writer writer = Files.newBufferedWriter(file)) {
				writer.write(contents);
			}
		} catch (IOException e) {
			VoiceChatScreenShare.LOGGER.error("Could not write {}: {}", file, e.getMessage());
		}
	}

	private static boolean bool(Properties properties, String key, boolean fallback) {
		String value = properties.getProperty(key);
		return value == null ? fallback : Boolean.parseBoolean(value.trim());
	}

	private static int integer(Properties properties, String key, int fallback) {
		String value = properties.getProperty(key);
		if (value == null) {
			return fallback;
		}
		try {
			return Integer.parseInt(value.trim());
		} catch (NumberFormatException e) {
			VoiceChatScreenShare.LOGGER.warn("{} is not a number in the config, using {}", key, fallback);
			return fallback;
		}
	}
}

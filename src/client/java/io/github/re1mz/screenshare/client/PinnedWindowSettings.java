package io.github.re1mz.screenshare.client;

import io.github.re1mz.screenshare.VoiceChatScreenShare;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Where the pinned window sits and how big it is.
 *
 * <p>Saved to disk, because a window you positioned once should stay put: having to drag it back
 * into place after every restart would make the feature not worth using.
 *
 * <p>Coordinates are in interface pixels from the top-left of the screen, the same units the HUD
 * is drawn in, so they survive a change of window size as well as anything can.
 */
public final class PinnedWindowSettings {

	public static final int MIN_WIDTH = 60;
	public static final int MAX_WIDTH = 480;

	private static final String FILE = "voice-chat-screen-share-window.properties";

	private static int x = 6;
	private static int y = -1;
	private static int width = 160;
	private static boolean loaded;

	private PinnedWindowSettings() {
	}

	public static int x() {
		return x;
	}

	/** Top edge. Negative means "not placed yet", so the window sits in the bottom-left corner. */
	public static int y() {
		return y;
	}

	public static int width() {
		return width;
	}

	public static boolean isPlaced() {
		return y >= 0;
	}

	public static void moveTo(int newX, int newY) {
		x = newX;
		y = Math.max(0, newY);
		save();
	}

	public static void resizeTo(int newWidth) {
		width = Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, newWidth));
		save();
	}

	public static void load() {
		if (loaded) {
			return;
		}
		loaded = true;

		Path file = path();
		if (!Files.exists(file)) {
			return;
		}
		Properties properties = new Properties();
		try (Reader reader = Files.newBufferedReader(file)) {
			properties.load(reader);
			x = Integer.parseInt(properties.getProperty("x", String.valueOf(x)));
			y = Integer.parseInt(properties.getProperty("y", String.valueOf(y)));
			width = Integer.parseInt(properties.getProperty("width", String.valueOf(width)));
		} catch (IOException | NumberFormatException e) {
			VoiceChatScreenShare.LOGGER.warn("Could not read the pinned window position: {}", e.getMessage());
		}
	}

	private static void save() {
		Properties properties = new Properties();
		properties.setProperty("x", String.valueOf(x));
		properties.setProperty("y", String.valueOf(y));
		properties.setProperty("width", String.valueOf(width));
		try (Writer writer = Files.newBufferedWriter(path())) {
			properties.store(writer, "Position and size of the pinned broadcast window");
		} catch (IOException e) {
			VoiceChatScreenShare.LOGGER.warn("Could not save the pinned window position: {}", e.getMessage());
		}
	}

	private static Path path() {
		return FabricLoader.getInstance().getConfigDir().resolve(FILE);
	}
}

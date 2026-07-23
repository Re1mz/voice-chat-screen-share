package io.github.re1mz.screenshare.client.gui;

/**
 * The picture presets offered in the menu.
 *
 * <p>The bitrate shown is measured, not guessed: tiling makes the real number depend on how
 * much of the screen moves, so these are typical figures for ordinary desktop use, marked
 * approximate. Fullscreen video costs far more, and no menu label can promise otherwise.
 */
public enum Quality {
	P480_15(480, 15, "~2.4 Mbit/s"),
	P480_30(480, 30, "~3.5 Mbit/s"),
	P720_15(720, 15, "~2.5 Mbit/s"),
	P720_30(720, 30, "~4.3 Mbit/s"),
	P1080_15(1080, 15, "~4.5 Mbit/s"),
	P1080_30(1080, 30, "~7.9 Mbit/s");

	private final int height;
	private final int fps;
	private final String bitrate;

	Quality(int height, int fps, String bitrate) {
		this.height = height;
		this.fps = fps;
		this.bitrate = bitrate;
	}

	public int height() {
		return height;
	}

	public int fps() {
		return fps;
	}

	public String label() {
		return height + "p · " + fps + " fps · " + bitrate;
	}

	public Quality next() {
		Quality[] all = values();
		return all[(ordinal() + 1) % all.length];
	}

	/** The preset matching a height and fps, or the default if the pair is not a preset. */
	public static Quality of(int height, int fps) {
		for (Quality quality : values()) {
			if (quality.height == height && quality.fps == fps) {
				return quality;
			}
		}
		return P720_30;
	}
}

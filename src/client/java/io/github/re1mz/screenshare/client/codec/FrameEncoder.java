package io.github.re1mz.screenshare.client.codec;

import io.github.re1mz.screenshare.client.capture.CapturedFrame;
import java.awt.image.BufferedImage;
import java.io.IOException;
import org.jetbrains.annotations.Nullable;

/**
 * Turns captured screens into frames small enough to send.
 *
 * <p>The screen is cut into a grid of {@value #TILE_SIZE} pixel tiles. Each tile is hashed and
 * compared against the previous frame, and only tiles that actually changed are sent. A
 * desktop is mostly still — reading a page changes nothing until it scrolls — so most frames
 * carry a handful of tiles or none at all.
 *
 * <p>Changed tiles are packed side by side into one image and compressed once. Compressing
 * them individually would attach a JPEG header of roughly a kilobyte to each, which on a
 * busy frame costs more than the picture data.
 *
 * <p>Every {@value #KEYFRAME_INTERVAL} frames the whole screen is sent regardless, so a
 * viewer who joins mid-broadcast gets a complete picture instead of a slowly filling mosaic.
 */
public class FrameEncoder {

	public static final int TILE_SIZE = 64;
	private static final int KEYFRAME_INTERVAL = 60;
	private static final float JPEG_QUALITY = 0.75f;

	private final FrameScaler scaler = new FrameScaler();
	private final int targetWidth;
	private final int targetHeight;
	private final int columns;
	private final int rows;

	private long[] tileHashes;
	private int[] atlas = new int[0];
	private int[] lastScaled = new int[0];
	private int frameId;
	private int framesSinceKeyframe = Integer.MAX_VALUE;

	public FrameEncoder(int targetWidth, int targetHeight) {
		this.targetWidth = targetWidth;
		this.targetHeight = targetHeight;
		this.columns = ceilDiv(targetWidth, TILE_SIZE);
		this.rows = ceilDiv(targetHeight, TILE_SIZE);
		this.tileHashes = new long[columns * rows];
		java.util.Arrays.fill(tileHashes, Long.MIN_VALUE);
	}

	/** Forces the next frame to carry the whole screen. */
	public void requestKeyframe() {
		framesSinceKeyframe = Integer.MAX_VALUE;
	}

	/**
	 * The most recent frame after scaling, at {@code targetWidth}×{@code targetHeight}.
	 *
	 * <p>Lets the streamer's own preview be built straight from these pixels instead of
	 * decoding the JPEG the encoder just produced — a full decode per frame that was the
	 * capture thread's heaviest step. The array is reused; copy before the next encode.
	 */
	public int[] scaledPixels() {
		return lastScaled;
	}

	/**
	 * Encodes a captured screen, or returns null when nothing changed and no keyframe is due.
	 *
	 * <p>Null is the common case on an idle desktop and costs almost nothing to reach: hashing
	 * a frame is far cheaper than compressing one.
	 */
	@Nullable
	public EncodedFrame encode(CapturedFrame frame) throws IOException {
		int[] pixels = scaler.scale(frame.argb(), frame.width(), frame.height(), targetWidth, targetHeight);
		lastScaled = pixels;

		boolean keyframe = framesSinceKeyframe >= KEYFRAME_INTERVAL;
		int[] changed = findChangedTiles(pixels, keyframe);

		if (changed.length == 0) {
			framesSinceKeyframe++;
			return null;
		}

		byte[] jpeg = compressAtlas(pixels, changed);
		framesSinceKeyframe = keyframe ? 0 : framesSinceKeyframe + 1;

		return new EncodedFrame(
				frameId++, System.currentTimeMillis(), targetWidth, targetHeight, keyframe, changed, jpeg);
	}

	private int[] findChangedTiles(int[] pixels, boolean keyframe) {
		int[] changed = new int[tileHashes.length];
		int count = 0;

		for (int tile = 0; tile < tileHashes.length; tile++) {
			long hash = hashTile(pixels, tile);
			if (keyframe || hash != tileHashes[tile]) {
				tileHashes[tile] = hash;
				changed[count++] = tile;
			}
		}
		return java.util.Arrays.copyOf(changed, count);
	}

	/**
	 * FNV-1a over the tile's pixels. Not cryptographic, but a collision would have to land on
	 * a tile that changed into an equally hashing tile, and the worst outcome is one stale
	 * square until the next keyframe cleans it up.
	 */
	private long hashTile(int[] pixels, int tile) {
		int startX = (tile % columns) * TILE_SIZE;
		int startY = (tile / columns) * TILE_SIZE;
		int endX = Math.min(startX + TILE_SIZE, targetWidth);
		int endY = Math.min(startY + TILE_SIZE, targetHeight);

		long hash = 0xCBF29CE484222325L;
		for (int y = startY; y < endY; y++) {
			int row = y * targetWidth;
			for (int x = startX; x < endX; x++) {
				hash = (hash ^ pixels[row + x]) * 0x100000001B3L;
			}
		}
		return hash;
	}

	/** Packs the changed tiles into one square-ish image and compresses it as a single JPEG. */
	private byte[] compressAtlas(int[] pixels, int[] changed) throws IOException {
		int atlasColumns = (int) Math.ceil(Math.sqrt(changed.length));
		int atlasRows = ceilDiv(changed.length, atlasColumns);
		int atlasWidth = atlasColumns * TILE_SIZE;
		int atlasHeight = atlasRows * TILE_SIZE;

		if (atlas.length != atlasWidth * atlasHeight) {
			atlas = new int[atlasWidth * atlasHeight];
		} else {
			java.util.Arrays.fill(atlas, 0xFF000000);
		}

		for (int i = 0; i < changed.length; i++) {
			int tile = changed[i];
			int sourceX = (tile % columns) * TILE_SIZE;
			int sourceY = (tile / columns) * TILE_SIZE;
			int width = Math.min(TILE_SIZE, targetWidth - sourceX);
			int height = Math.min(TILE_SIZE, targetHeight - sourceY);

			int destX = (i % atlasColumns) * TILE_SIZE;
			int destY = (i / atlasColumns) * TILE_SIZE;

			for (int y = 0; y < height; y++) {
				System.arraycopy(
						pixels, (sourceY + y) * targetWidth + sourceX,
						atlas, (destY + y) * atlasWidth + destX,
						width);
			}
		}

		BufferedImage image = new BufferedImage(atlasWidth, atlasHeight, BufferedImage.TYPE_INT_RGB);
		image.setRGB(0, 0, atlasWidth, atlasHeight, atlas, 0, atlasWidth);
		return JpegCodec.encode(image);
	}

	private static int ceilDiv(int value, int divisor) {
		return (value + divisor - 1) / divisor;
	}
}

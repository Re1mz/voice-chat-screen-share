package io.github.re1mz.screenshare.client.codec;

import java.io.IOException;
import org.jetbrains.annotations.Nullable;

/**
 * Rebuilds the streamer's screen on a viewer's machine.
 *
 * <p>Holds one canvas and paints each arriving frame's tiles into it. Tiles nobody sent stay
 * exactly as they were, which is the whole point: an unchanged region costs nothing to keep.
 */
public class FrameDecoder {

	private int[] canvas = new int[0];
	private int width;
	private int height;
	private boolean hasKeyframe;

	/**
	 * Applies a frame to the canvas.
	 *
	 * <p>Frames arriving before the first keyframe are ignored. Painting them would build a
	 * picture out of scattered fragments over a black background, which looks broken; waiting
	 * for a complete frame costs at most a second and starts clean.
	 *
	 * @return true if the canvas changed
	 */
	public boolean apply(EncodedFrame frame) throws IOException {
		if (!hasKeyframe && !frame.keyframe()) {
			return false;
		}

		if (width != frame.width() || height != frame.height()) {
			// The streamer changed quality mid-broadcast, so the old canvas means nothing.
			width = frame.width();
			height = frame.height();
			canvas = new int[width * height];
			if (!frame.keyframe()) {
				hasKeyframe = false;
				return false;
			}
		}

		JpegCodec.Decoded atlas = JpegCodec.decode(frame.atlasJpeg());

		int columns = ceilDiv(width, FrameEncoder.TILE_SIZE);
		int atlasColumns = Math.max(1, atlas.width() / FrameEncoder.TILE_SIZE);
		int[] tiles = frame.tileIndices();

		for (int i = 0; i < tiles.length; i++) {
			int tile = tiles[i];
			int destX = (tile % columns) * FrameEncoder.TILE_SIZE;
			int destY = (tile / columns) * FrameEncoder.TILE_SIZE;
			int tileWidth = Math.min(FrameEncoder.TILE_SIZE, width - destX);
			int tileHeight = Math.min(FrameEncoder.TILE_SIZE, height - destY);
			if (tileWidth <= 0 || tileHeight <= 0) {
				// A tile index we cannot place: either a corrupt packet or a version mismatch.
				continue;
			}

			int sourceX = (i % atlasColumns) * FrameEncoder.TILE_SIZE;
			int sourceY = (i / atlasColumns) * FrameEncoder.TILE_SIZE;
			if (sourceX + tileWidth > atlas.width() || sourceY + tileHeight > atlas.height()) {
				// The atlas is smaller than the tile list claims: a truncated or mismatched
				// frame. Skip rather than read past the end of the array.
				continue;
			}

			for (int y = 0; y < tileHeight; y++) {
				System.arraycopy(
						atlas.argb(), (sourceY + y) * atlas.width() + sourceX,
						canvas, (destY + y) * width + destX,
						tileWidth);
			}
		}

		hasKeyframe = true;
		return true;
	}

	/** The current picture, or null before the first keyframe arrives. */
	@Nullable
	public int[] canvas() {
		return hasKeyframe ? canvas : null;
	}

	public int width() {
		return width;
	}

	public int height() {
		return height;
	}

	public void reset() {
		hasKeyframe = false;
	}

	private static int ceilDiv(int value, int divisor) {
		return (value + divisor - 1) / divisor;
	}
}

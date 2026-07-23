package io.github.re1mz.screenshare.client.codec;

/**
 * One frame on the wire: the tiles that changed since the previous frame, packed together
 * into a single JPEG.
 *
 * <p>{@code tileIndices} names which tiles the atlas holds and in what order, counted
 * left-to-right then top-to-bottom across the frame. A viewer paints each one into its slot
 * and leaves everything else alone.
 *
 * @param frameId          increments per frame, so a viewer can tell dropped frames from
 *                         a still screen
 * @param timestampMillis  when the frame was captured. Nothing reads it yet; it is here so
 *                         audio can be lined up against video later without a format change
 * @param keyframe         true when every tile is present, letting a newly arrived viewer
 *                         start from a complete picture
 */
public record EncodedFrame(
		int frameId,
		long timestampMillis,
		int width,
		int height,
		boolean keyframe,
		int[] tileIndices,
		byte[] atlasJpeg) {

	public int tileCount() {
		return tileIndices.length;
	}

	/** Payload size in bytes, which is what actually costs bandwidth. */
	public int byteSize() {
		return atlasJpeg.length + tileIndices.length * Integer.BYTES;
	}
}

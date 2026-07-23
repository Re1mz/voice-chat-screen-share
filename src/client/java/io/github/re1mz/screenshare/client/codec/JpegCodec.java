package io.github.re1mz.screenshare.client.codec;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.re1mz.screenshare.VoiceChatScreenShare;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;

/**
 * JPEG compression, with a way back out when the Java runtime's own decoder will not play.
 *
 * <p>Inside the game {@code ImageIO.read} was returning null on images {@code ImageIO} had
 * just written itself. Rather than pick a theory, decoding tries ImageIO and falls back to
 * the decoder Minecraft already ships, reporting once which one worked. Two independent
 * paths also means a future Java or launcher quirk cannot take screen sharing down with it.
 */
public final class JpegCodec {

	private static final float QUALITY = 0.75f;

	/** A decoded picture: packed ARGB, row by row. */
	public record Decoded(int width, int height, int[] argb) {}

	private static volatile boolean reportedPath;

	private JpegCodec() {
	}

	static {
		// Writing a temporary file per frame would be absurd, and on a locked-down machine it
		// is also a way for decoding to fail outright.
		ImageIO.setUseCache(false);
	}

	public static byte[] encode(BufferedImage image) throws IOException {
		Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
		if (!writers.hasNext()) {
			throw new IOException("No JPEG encoder available in this Java runtime");
		}

		ImageWriter writer = writers.next();
		try {
			ImageWriteParam params = writer.getDefaultWriteParam();
			params.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
			params.setCompressionQuality(QUALITY);

			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (MemoryCacheImageOutputStream stream = new MemoryCacheImageOutputStream(bytes)) {
				writer.setOutput(stream);
				writer.write(null, new IIOImage(image, null, null), params);
			}
			return bytes.toByteArray();
		} finally {
			writer.dispose();
		}
	}

	public static Decoded decode(byte[] jpeg) throws IOException {
		if (jpeg.length == 0) {
			throw new IOException("Empty image");
		}

		Decoded viaImageIo = tryImageIo(jpeg);
		if (viaImageIo != null) {
			report("ImageIO");
			return viaImageIo;
		}

		Decoded viaNativeImage = tryNativeImage(jpeg);
		if (viaNativeImage != null) {
			report("Minecraft's own decoder");
			return viaNativeImage;
		}

		throw new IOException("Neither decoder could read " + describe(jpeg));
	}

	private static Decoded tryImageIo(byte[] jpeg) {
		try {
			BufferedImage image = ImageIO.read(new ByteArrayInputStream(jpeg));
			if (image == null) {
				return null;
			}
			int width = image.getWidth();
			int height = image.getHeight();
			int[] argb = new int[width * height];
			image.getRGB(0, 0, width, height, argb, 0, width);
			return new Decoded(width, height, argb);
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	/**
	 * Minecraft's decoder, which is native and always present wherever the game runs.
	 */
	private static Decoded tryNativeImage(byte[] jpeg) {
		try (NativeImage image = NativeImage.read(jpeg)) {
			return new Decoded(image.getWidth(), image.getHeight(), image.getPixels());
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	private static void report(String path) {
		if (!reportedPath) {
			reportedPath = true;
			VoiceChatScreenShare.LOGGER.info("Decoding video with {}", path);
		}
	}

	/** Enough detail to tell "the bytes are wrong" from "the decoder is missing". */
	private static String describe(byte[] jpeg) {
		StringBuilder head = new StringBuilder();
		for (int i = 0; i < Math.min(4, jpeg.length); i++) {
			head.append(String.format("%02X ", jpeg[i]));
		}
		boolean looksLikeJpeg = jpeg.length > 2
				&& (jpeg[0] & 0xFF) == 0xFF && (jpeg[1] & 0xFF) == 0xD8;
		return jpeg.length + " bytes starting " + head.toString().trim()
				+ (looksLikeJpeg ? " (a valid JPEG header, so the decoder is the problem)" : " (not a JPEG header)");
	}
}

package io.github.re1mz.screenshare.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.re1mz.screenshare.VoiceChatScreenShare;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * A live picture on the GPU, addressed by an {@link Identifier} like any other texture.
 *
 * <p>Pixels are written a whole frame at a time through the image's backing buffer. Setting
 * them one at a time would mean nearly a million calls per frame at 720p, which is enough on
 * its own to cost more than everything else the mod does.
 *
 * <p>Must be touched only from the render thread; the GPU handle is not shared.
 */
public class StreamTexture implements AutoCloseable {

	private final Identifier id;

	@Nullable
	private DynamicTexture texture;
	private int width;
	private int height;
	/** Reused scratch for the colour conversion, so a frame costs no allocation. */
	private int[] converted = new int[0];
	private boolean verified;

	public StreamTexture(Identifier id) {
		this.id = id;
	}

	public Identifier id() {
		return id;
	}

	public boolean hasPicture() {
		return texture != null;
	}

	public int width() {
		return width;
	}

	public int height() {
		return height;
	}

	/** Replaces the picture. Reallocates only when the size changes. */
	public void update(int[] argb, int frameWidth, int frameHeight) {
		if (frameWidth <= 0 || frameHeight <= 0) {
			return;
		}
		if (texture == null || width != frameWidth || height != frameHeight) {
			resize(frameWidth, frameHeight);
		}

		DynamicTexture active = texture;
		NativeImage image = active.getPixels();
		if (image == null) {
			return;
		}

		int pixels = frameWidth * frameHeight;
		if (converted.length != pixels) {
			converted = new int[pixels];
		}
		// Capture hands us ARGB; the texture wants red and blue the other way round.
		for (int i = 0; i < pixels; i++) {
			int colour = argb[i];
			converted[i] = (colour & 0xFF00FF00) | ((colour & 0xFF) << 16) | ((colour >> 16) & 0xFF);
		}

		ByteBuffer bytes = image.getPixelBytes().duplicate().order(ByteOrder.nativeOrder());
		IntBuffer ints = bytes.asIntBuffer();
		ints.put(converted, 0, Math.min(pixels, ints.remaining()));

		active.upload();
		verifyOnce(image, argb);
	}

	/**
	 * Reads one pixel back after the first upload and compares it with the source.
	 *
	 * <p>A blank picture can come from the pixels never reaching the image or from the image
	 * never reaching the screen, and the two look identical. This says which, once, for the
	 * price of a single pixel read.
	 */
	private void verifyOnce(NativeImage image, int[] argb) {
		if (verified) {
			return;
		}
		verified = true;

		int middle = (height / 2) * width + width / 2;
		int source = argb[Math.min(middle, argb.length - 1)];
		int stored = image.getPixel(width / 2, height / 2);
		if (source != stored) {
			// Worth shouting about: it means a blank picture is the upload's fault, not the
			// renderer's, and the two are indistinguishable on screen.
			VoiceChatScreenShare.LOGGER.warn(
					"Pixels are not landing in the texture at {}x{}: source {} stored {}",
					width, height, String.format("%08X", source), String.format("%08X", stored));
		} else {
			VoiceChatScreenShare.LOGGER.debug("Texture upload verified at {}x{}", width, height);
		}
	}

	private void resize(int frameWidth, int frameHeight) {
		close();
		width = frameWidth;
		height = frameHeight;
		verified = false;
		texture = new DynamicTexture(id::toString, frameWidth, frameHeight, false);
		Minecraft.getInstance().getTextureManager().register(id, texture);
	}

	@Override
	public void close() {
		if (texture != null) {
			Minecraft.getInstance().getTextureManager().release(id);
			texture.close();
			texture = null;
		}
		width = 0;
		height = 0;
	}
}

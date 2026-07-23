package io.github.re1mz.screenshare.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Vector3f;

/** Shared vertex plumbing for the flat, unlit surfaces this mod draws in the world. */
public final class Quads {

	/** Full daylight, so a screen stays readable in a cave the way a real one would. */
	public static final int FULL_BRIGHT = 0xF000F0;

	/**
	 * The lighting normal used for every surface here.
	 *
	 * <p>Pointing it straight up rather than along the surface keeps the picture evenly lit
	 * from every angle, instead of dimming as a camera-facing normal swings past the world
	 * light. It does not affect which way a quad faces — vertex order decides that.
	 */
	public static final org.joml.Vector3f UP = new org.joml.Vector3f(0f, 1f, 0f);

	private Quads() {
	}

	public static void vertex(
			PoseStack.Pose pose, VertexConsumer vertices, Vector3f at,
			float u, float v, int colour, Vector3f normal) {
		vertices.addVertex(pose, at.x, at.y, at.z)
				.setColor(colour)
				.setUv(u, v)
				.setOverlay(OverlayTexture.NO_OVERLAY)
				.setLight(FULL_BRIGHT)
				.setNormal(pose, normal.x, normal.y, normal.z);
	}

	/** A corner offset from {@code centre} by {@code x} along right and {@code y} along up. */
	public static Vector3f corner(Vector3f centre, Vector3f right, Vector3f up, float x, float y) {
		return new Vector3f(centre)
				.add(right.x * x, right.y * x, right.z * x)
				.add(up.x * y, up.y * y, up.z * y);
	}
}

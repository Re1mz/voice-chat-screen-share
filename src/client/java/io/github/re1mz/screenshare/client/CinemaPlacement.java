package io.github.re1mz.screenshare.client;

import net.minecraft.world.phys.Vec3;

/**
 * Where a cinema-mode screen sits in the world, and how it is turned.
 *
 * <p>Immutable: each scroll produces a new placement rather than mutating one, so the render
 * thread never reads a half-updated position.
 *
 * @param pos   centre of the screen, in world coordinates
 * @param scale height of the screen in blocks
 * @param yaw   rotation around the vertical axis, degrees
 * @param tilt  lean toward or away from the viewer, degrees
 */
public record CinemaPlacement(Vec3 pos, float scale, float yaw, float tilt) {

	public static final float MIN_SCALE = 0.5f;
	public static final float MAX_SCALE = 10.0f;

	public CinemaPlacement withPos(Vec3 newPos) {
		return new CinemaPlacement(newPos, scale, yaw, tilt);
	}

	public CinemaPlacement withScale(float newScale) {
		return new CinemaPlacement(pos, clamp(newScale, MIN_SCALE, MAX_SCALE), yaw, tilt);
	}

	public CinemaPlacement withYaw(float newYaw) {
		return new CinemaPlacement(pos, scale, wrap(newYaw), tilt);
	}

	public CinemaPlacement withTilt(float newTilt) {
		return new CinemaPlacement(pos, scale, yaw, clamp(newTilt, -85f, 85f));
	}

	private static float clamp(float value, float min, float max) {
		return Math.max(min, Math.min(max, value));
	}

	private static float wrap(float degrees) {
		float d = degrees % 360f;
		return d < 0 ? d + 360f : d;
	}
}

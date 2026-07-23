package io.github.re1mz.screenshare.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * The streamer's placement of their own cinema screen, and the placement editing mode.
 *
 * <p>While editing, the scroll wheel is taken over: it normally changes hotbar slots, but here
 * it moves, scales, rotates and tilts the screen, chosen by which modifier key is held. The
 * screen pulses white so it is obvious it is being placed rather than sitting finished.
 *
 * <p>Client-local for now: the streamer sees and positions their own screen. Sending the
 * placement to viewers so they see it in the same spot is the next step.
 */
public final class PlacementController {

	private static final double MOVE_STEP = 0.35;
	private static final float SCALE_STEP = 0.15f;
	private static final float ROTATE_STEP = 6f;
	private static final float TILT_STEP = 6f;

	@Nullable
	private static volatile CinemaPlacement placement;
	private static volatile boolean editing;

	private PlacementController() {
	}

	@Nullable
	public static CinemaPlacement placement() {
		return placement;
	}

	public static boolean isEditing() {
		return editing;
	}

	/**
	 * Puts the screen a few blocks ahead of the player, facing them. Called when cinema mode is
	 * switched on so the screen appears at once and resets to a sensible spot each time, rather
	 * than lingering wherever it was last left.
	 */
	public static void resetInFront() {
		Player player = Minecraft.getInstance().player;
		if (player == null) {
			return;
		}
		Vec3 eye = player.getEyePosition();
		Vec3 ahead = eye.add(player.getLookAngle().scale(3.0));
		placement = new CinemaPlacement(ahead, 1.5f, player.getYRot() + 180f, 0f);
	}

	/** Begins editing the placement, seeding one in front if there is none yet. */
	public static void begin() {
		if (placement == null) {
			resetInFront();
		}
		editing = true;
	}

	/** Ends editing but keeps the placement, so the screen stays where it was left. */
	public static void finish() {
		editing = false;
	}

	public static void clear() {
		editing = false;
		placement = null;
	}

	/**
	 * Applies one scroll notch while editing.
	 *
	 * @param amount  scroll delta, positive for up
	 * @return true if the scroll was consumed and should not reach the hotbar
	 */
	public static boolean onScroll(double amount, boolean shift, boolean ctrl, boolean alt) {
		CinemaPlacement current = placement;
		if (!editing || current == null) {
			return false;
		}

		if (shift) {
			placement = current.withScale(current.scale() + (float) amount * SCALE_STEP);
		} else if (ctrl) {
			placement = current.withYaw(current.yaw() + (float) amount * ROTATE_STEP);
		} else if (alt) {
			placement = current.withTilt(current.tilt() + (float) amount * TILT_STEP);
		} else {
			// Move along the streamer's look: up pushes the screen away, down pulls it closer.
			Player player = Minecraft.getInstance().player;
			if (player != null) {
				Vec3 move = player.getLookAngle().scale(amount * MOVE_STEP);
				placement = current.withPos(current.pos().add(move));
			}
		}
		return true;
	}
}

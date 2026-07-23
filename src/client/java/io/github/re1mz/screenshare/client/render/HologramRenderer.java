package io.github.re1mz.screenshare.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.re1mz.screenshare.VoiceChatScreenShare;
import io.github.re1mz.screenshare.client.CinemaPlacement;
import io.github.re1mz.screenshare.client.LocalBroadcast;
import io.github.re1mz.screenshare.client.PlacementController;
import io.github.re1mz.screenshare.client.RemoteBroadcasts;
import io.github.re1mz.screenshare.client.net.ClientRelay;
import java.util.UUID;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Draws watched broadcasts as screens floating in the world.
 *
 * <p>In eye mode the screen hangs a block in front of the streamer and turns with their head,
 * as though projected from their eyes. It faces the people standing in front of them — the
 * streamer themselves sees nothing there, only their own preview in the corner.
 */
public final class HologramRenderer {

	/** Metres in front of the streamer's eyes. */
	private static final float DISTANCE = 1.0f;
	/** Height in blocks. Width follows from the picture's own proportions. */
	private static final float HEIGHT = 1.5f;
	/** Beyond this the hologram is not drawn, matching the range the icon appears at. */
	private static final double VIEW_DISTANCE = 32.0;
	/** Half the gap between the two faces, in blocks. Five millimetres of nothing. */
	private static final float THICKNESS = 0.0025f;

	/** The streamer's own screen for cinema placement, updated from the local preview. */
	private static final StreamTexture LOCAL_CINEMA = new StreamTexture(VoiceChatScreenShare.id("local_cinema"));
	/** Flat white, for the pulsing flash while placing. */
	private static final net.minecraft.resources.Identifier WHITE = VoiceChatScreenShare.id("textures/white.png");

	private HologramRenderer() {
	}

	public static void register() {
		// The stage built for handing custom geometry to the renderer, rather than drawing at
		// it directly. Under the Vulkan backend there is no "draw now" to reach for.
		LevelRenderEvents.COLLECT_SUBMITS.register(HologramRenderer::render);
	}

	private static void render(LevelRenderContext context) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.level == null) {
			return;
		}

		PoseStack poseStack = context.poseStack();
		Vec3 camera = minecraft.gameRenderer.mainCamera().position();

		for (UUID streamer : RemoteBroadcasts.watchingIn(RemoteBroadcasts.ViewMode.HOLOGRAM)) {
			StreamTexture texture = RemoteBroadcasts.textureFor(streamer);
			if (texture == null) {
				continue;
			}

			AbstractClientPlayer player = playerOf(streamer);
			if (player == null) {
				continue;
			}

			// The streamer may have placed their screen at a fixed spot; if so, draw it there
			// instead of following their head.
			CinemaPlacement cinema = ClientRelay.placementOf(streamer);
			if (cinema != null) {
				if (cinema.pos().distanceToSqr(camera) <= VIEW_DISTANCE * VIEW_DISTANCE) {
					// Viewers never see the placement flash — that is the streamer's own editing cue.
					drawFixedScreen(context, camera, cinema, texture, false);
				}
				continue;
			}

			Vec3 eyes = player.getEyePosition(minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false));
			if (eyes.distanceToSqr(camera) > VIEW_DISTANCE * VIEW_DISTANCE) {
				continue;
			}

			drawScreen(context, poseStack, camera, player, eyes, texture);
		}

		renderLocalCinema(context, camera);
	}

	private static void drawScreen(
			LevelRenderContext context, PoseStack poseStack, Vec3 camera,
			AbstractClientPlayer player, Vec3 eyes, StreamTexture texture) {

		float partial = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
		float yaw = player.getViewYRot(partial);
		float pitch = player.getViewXRot(partial);

		// A basis built from where the streamer is looking: forward out of their eyes, right
		// across their view, up perpendicular to both. The screen lives in the right/up plane.
		Vector3f forward = direction(yaw, pitch);
		Vector3f right = new Vector3f(forward).cross(new Vector3f(0f, 1f, 0f));
		if (right.lengthSquared() < 1.0e-4f) {
			// Looking straight up or down leaves "right" undefined; fall back to the body's yaw.
			right.set(direction(yaw + 90f, 0f));
		}
		right.normalize();
		Vector3f up = new Vector3f(right).cross(forward).normalize();

		// Flip to the streamer's left, because the picture is not for them. Whoever they are
		// facing is looking back the other way, so the streamer's right is the viewer's left —
		// laying the image out along the streamer's right hands the viewer a mirror image.
		right.negate();

		float height = HEIGHT;
		float width = height * texture.width() / (float) texture.height();

		Vector3f centre = new Vector3f(forward).mul(DISTANCE);

		poseStack.pushPose();
		poseStack.translate(eyes.x - camera.x, eyes.y - camera.y, eyes.z - camera.z);

		submitScreen(context, poseStack, texture.id(),
				(pose, vertices) -> emitQuad(pose, vertices, centre, right, up, forward, width, height, 0xFFFFFFFF));

		poseStack.popPose();
	}

	/**
	 * Draws the screen twice, which is what makes it both solid and unshaded.
	 *
	 * <p>The first pass is opaque and writes depth, so clouds and the block-selection outline
	 * behind the screen are hidden instead of bleeding through. The second is emissive, painting
	 * the picture at full brightness on top — no world shading, so no uniform dimming — and it
	 * draws late enough to cover name tags rather than let them show through. Neither pass alone
	 * does both.
	 */
	private static void submitScreen(
			LevelRenderContext context, PoseStack poseStack, net.minecraft.resources.Identifier texture,
			net.minecraft.client.renderer.SubmitNodeCollector.CustomGeometryRenderer geometry) {
		context.submitNodeCollector().submitCustomGeometry(poseStack, RenderTypes.entityCutout(texture), geometry);
		context.submitNodeCollector().submitCustomGeometry(poseStack, RenderTypes.entityTranslucentEmissive(texture), geometry);
	}

	/**
	 * The streamer's own cinema screen, at the fixed spot they placed it.
	 *
	 * <p>Client-local: only the streamer sees this for now, which is what placement needs.
	 * Sending it to viewers is the next step. While being placed it pulses, so it is obvious it
	 * is not yet finished.
	 */
	private static void renderLocalCinema(LevelRenderContext context, Vec3 camera) {
		if (!LocalBroadcast.isLive() || LocalBroadcast.displayMode() != LocalBroadcast.DisplayMode.CINEMA) {
			return;
		}
		CinemaPlacement placement = PlacementController.placement();
		LocalBroadcast.Picture picture = LocalBroadcast.picture();
		if (placement == null || picture == null) {
			return;
		}

		LOCAL_CINEMA.update(picture.argb(), picture.width(), picture.height());
		if (!LOCAL_CINEMA.hasPicture()) {
			return;
		}

		drawFixedScreen(context, camera, placement, LOCAL_CINEMA, PlacementController.isEditing());
	}

	private static void drawFixedScreen(
			LevelRenderContext context, Vec3 camera, CinemaPlacement placement, StreamTexture texture, boolean editing) {

		Vector3f normal = direction(placement.yaw(), placement.tilt());
		Vector3f right = new Vector3f(normal).cross(new Vector3f(0f, 1f, 0f));
		if (right.lengthSquared() < 1.0e-4f) {
			right.set(direction(placement.yaw() + 90f, 0f));
		}
		right.normalize();
		Vector3f up = new Vector3f(right).cross(normal).normalize();
		// Same flip as eye mode: without it the picture reads mirrored to the people looking at it.
		right.negate();

		float height = placement.scale();
		float width = height * texture.width() / (float) texture.height();

		PoseStack poseStack = context.poseStack();
		poseStack.pushPose();
		poseStack.translate(placement.pos().x - camera.x, placement.pos().y - camera.y, placement.pos().z - camera.z);

		Vector3f finalRight = right;
		submitScreen(context, poseStack, texture.id(),
				(pose, vertices) -> emitQuad(pose, vertices, new Vector3f(), finalRight, up, normal, width, height, 0xFFFFFFFF));

		if (editing) {
			// A white sheet over the screen, its transparency rising and falling, so the screen
			// flashes white while it is being placed. Nudged a hair forward so it sits on top of
			// the picture rather than fighting it for depth.
			float t = (float) ((Math.sin(System.currentTimeMillis() / 180.0) + 1) / 2);
			int alpha = (int) (t * 0xC0);
			int colour = (alpha << 24) | 0xFFFFFF;
			Vector3f overlayCentre = new Vector3f(normal).mul(0.01f);
			RenderType white = RenderTypes.entityTranslucentEmissive(WHITE);
			context.submitNodeCollector().submitCustomGeometry(poseStack, white,
					(pose, vertices) -> emitQuad(pose, vertices, overlayCentre, finalRight, up, normal, width, height, colour));
		}

		poseStack.popPose();
	}

	/**
	 * Emits the screen twice, once for each side.
	 *
	 * <p>The back face is not merely the front wound the other way: its horizontal texture
	 * coordinates are mirrored as well. A flat quad seen from behind always reads backwards,
	 * so without that, walking around a broadcast would turn the picture into a mirror image.
	 * Mirroring the coordinates too makes it read correctly from either side, the way a
	 * double-sided sign does.
	 */
	private static void emitQuad(
			PoseStack.Pose pose, VertexConsumer vertices, Vector3f centre,
			Vector3f right, Vector3f up, Vector3f normal, float width, float height, int colour) {

		float halfWidth = width / 2f;
		float halfHeight = height / 2f;

		// Give the screen a sliver of thickness. Two faces sharing a plane sit at the same
		// depth, and the depth buffer cannot tell which is nearer, so the two flicker against
		// each other pixel by pixel. Five millimetres is far too small to see and far more
		// than the depth buffer needs to make up its mind.
		Vector3f frontOffset = new Vector3f(normal).mul(THICKNESS);
		Vector3f frontCentre = new Vector3f(centre).add(frontOffset);
		Vector3f backCentre = new Vector3f(centre).sub(frontOffset);

		Vector3f topLeft = Quads.corner(frontCentre, right, up, -halfWidth, halfHeight);
		Vector3f topRight = Quads.corner(frontCentre, right, up, halfWidth, halfHeight);
		Vector3f bottomRight = Quads.corner(frontCentre, right, up, halfWidth, -halfHeight);
		Vector3f bottomLeft = Quads.corner(frontCentre, right, up, -halfWidth, -halfHeight);

		// Lighting normal points straight up on every vertex, not along the screen's facing.
		// The engine darkens a surface by how its normal meets the world light, so a normal
		// that turns with the billboard makes the picture dim and brighten as you walk around
		// it. A constant up normal keeps it evenly lit from every angle. It plays no part in
		// which way the quad faces — the vertex order does that.
		Quads.vertex(pose, vertices, topLeft, 0f, 0f, colour, Quads.UP);
		Quads.vertex(pose, vertices, bottomLeft, 0f, 1f, colour, Quads.UP);
		Quads.vertex(pose, vertices, bottomRight, 1f, 1f, colour, Quads.UP);
		Quads.vertex(pose, vertices, topRight, 1f, 0f, colour, Quads.UP);

		// Same shape a hair behind, opposite winding, and the horizontal coordinates swapped
		// so this side reads the right way round too.
		Vector3f backTopLeft = Quads.corner(backCentre, right, up, -halfWidth, halfHeight);
		Vector3f backTopRight = Quads.corner(backCentre, right, up, halfWidth, halfHeight);
		Vector3f backBottomRight = Quads.corner(backCentre, right, up, halfWidth, -halfHeight);
		Vector3f backBottomLeft = Quads.corner(backCentre, right, up, -halfWidth, -halfHeight);

		Quads.vertex(pose, vertices, backTopRight, 0f, 0f, colour, Quads.UP);
		Quads.vertex(pose, vertices, backBottomRight, 0f, 1f, colour, Quads.UP);
		Quads.vertex(pose, vertices, backBottomLeft, 1f, 1f, colour, Quads.UP);
		Quads.vertex(pose, vertices, backTopLeft, 1f, 0f, colour, Quads.UP);
	}



	/** Unit vector for a yaw and pitch in degrees, in Minecraft's axes. */
	private static Vector3f direction(float yaw, float pitch) {
		float yawRadians = (float) Math.toRadians(-yaw);
		float pitchRadians = (float) Math.toRadians(-pitch);
		float cosPitch = (float) Math.cos(pitchRadians);
		return new Vector3f(
				(float) Math.sin(yawRadians) * cosPitch,
				(float) Math.sin(pitchRadians),
				(float) Math.cos(yawRadians) * cosPitch).normalize();
	}

	private static AbstractClientPlayer playerOf(UUID id) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.level == null) {
			return null;
		}
		for (AbstractClientPlayer player : minecraft.level.players()) {
			if (player.getUUID().equals(id)) {
				return player;
			}
		}
		return null;
	}
}

package io.github.re1mz.screenshare.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.re1mz.screenshare.VoiceChatScreenShare;
import io.github.re1mz.screenshare.client.HiddenStreamers;
import io.github.re1mz.screenshare.client.RemoteBroadcasts;
import io.github.re1mz.screenshare.client.net.ClientRelay;
import java.util.UUID;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The icon beside a broadcasting player's name, and the click that opens their screen.
 *
 * <p>It sits at name tag height, just to the left of the name, the same place Simple Voice
 * Chat puts its muted marker — a spot players already read without being told to.
 *
 * <p>Nothing is ever shown to a viewer who did not ask for it. The icon says a broadcast
 * exists; watching is a decision, and the picture appears only once that decision is made.
 */
public final class HeadIconRenderer {

	/** Plain screen: you are watching this. */
	private static final Identifier ICON_ON = VoiceChatScreenShare.id("textures/gui/head_icon_on.png");
	/** Struck through: the broadcast is there, you are not watching it. */
	private static final Identifier ICON_OFF = VoiceChatScreenShare.id("textures/gui/head_icon_off.png");

	/** The scale vanilla draws name tags at, so the icon matches the text beside it. */
	private static final float NAME_TAG_SCALE = 0.025f;
	/** Roughly the height of name tag text, so the icon reads as part of the same line. */
	private static final float SIZE = 0.25f;
	/** Gap between the icon and the name — small, so it hugs the name rather than floats off. */
	private static final float GAP = 0.01f;
	/** Height above the player, a touch above the name tag line. */
	private static final float NAME_TAG_HEIGHT = 0.38f;
	private static final double VIEW_DISTANCE = 32.0;
	private static final int HIDDEN_COLOUR = 0xFF707070;

	/** True while the use button is held, so holding it does not toggle over and over. */
	private static boolean useHeld;

	private HeadIconRenderer() {
	}

	public static void register() {
		LevelRenderEvents.COLLECT_SUBMITS.register(HeadIconRenderer::render);

		// The click is caught in a mixin, which fires while the button is down rather than
		// once per press. Releasing it here is what turns held-down into a single action.
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (!client.options.keyUse.isDown()) {
				useHeld = false;
			}
		});
	}

	/**
	 * Handles a right click aimed at an icon.
	 *
	 * @return true if the click was ours and the game should not act on it
	 */
	public static boolean handleUseClick() {
		// Only reached from gameplay: the game does not start a use while a menu is open.
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.player == null) {
			return false;
		}

		UUID targeted = targetedStreamer();
		if (targeted == null) {
			return false;
		}

		// Swallow the click for as long as the button is down, but act only on the press.
		if (useHeld) {
			return true;
		}
		useHeld = true;

		boolean sneaking = minecraft.options.keyShift.isDown();
		if (sneaking) {
			HiddenStreamers.toggle(targeted);
			minecraft.player.sendOverlayMessage(Component.translatable(
					HiddenStreamers.isHidden(targeted)
							? "message.voice-chat-screen-share.streamer_hidden"
							: "message.voice-chat-screen-share.streamer_shown"));
		} else if (HiddenStreamers.isHidden(targeted)) {
			// Silently doing nothing would read as a broken mod. Say what would undo it.
			minecraft.player.sendOverlayMessage(
					Component.translatable("message.voice-chat-screen-share.hidden_hint"));
		} else {
			RemoteBroadcasts.toggle(targeted);
		}
		return true;
	}

	private static void render(LevelRenderContext context) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.level == null || minecraft.player == null) {
			return;
		}

		Camera camera = minecraft.gameRenderer.mainCamera();
		Vec3 cameraPosition = camera.position();
		PoseStack poseStack = context.poseStack();

		// The icon always turns to face the camera, so it is built from the camera's axes.
		Vector3f right = new Vector3f(camera.leftVector()).negate();
		Vector3f up = new Vector3f(camera.upVector());

		for (ClientRelay.KnownBroadcast broadcast : ClientRelay.broadcasts()) {
			// Group broadcasts are watched from the list, never with a world icon.
			if (broadcast.groupOnly()) {
				continue;
			}
			UUID streamer = broadcast.streamer();
			AbstractClientPlayer player = playerOf(streamer);
			if (player == null || player == minecraft.player) {
				continue;
			}

			Vec3 at = iconCentre(player, right);
			if (at.distanceToSqr(cameraPosition) > VIEW_DISTANCE * VIEW_DISTANCE) {
				continue;
			}

			Identifier texture = RemoteBroadcasts.isWatching(streamer) ? ICON_ON : ICON_OFF;
			int colour = HiddenStreamers.isHidden(streamer) ? HIDDEN_COLOUR : 0xFFFFFFFF;

			poseStack.pushPose();
			poseStack.translate(at.x - cameraPosition.x, at.y - cameraPosition.y, at.z - cameraPosition.z);

			// entityCutout writes depth so the icon is not drawn through walls, and the up
			// normal keeps it evenly lit rather than darkening as the camera circles.
			context.submitNodeCollector().submitCustomGeometry(
					poseStack, RenderTypes.entityCutout(texture),
					(pose, vertices) -> {
						Vector3f centre = new Vector3f();
						float half = SIZE / 2f;
						Quads.vertex(pose, vertices, Quads.corner(centre, right, up, -half, half), 0f, 0f, colour, Quads.UP);
						Quads.vertex(pose, vertices, Quads.corner(centre, right, up, -half, -half), 0f, 1f, colour, Quads.UP);
						Quads.vertex(pose, vertices, Quads.corner(centre, right, up, half, -half), 1f, 1f, colour, Quads.UP);
						Quads.vertex(pose, vertices, Quads.corner(centre, right, up, half, half), 1f, 0f, colour, Quads.UP);
					});

			poseStack.popPose();
		}
	}

	/**
	 * Which broadcaster's icon the crosshair is on, if any.
	 *
	 * <p>The icon has no hitbox, so the game's own targeting cannot see it. Because it always
	 * faces the camera, treating it as a sphere at its centre is exact rather than an
	 * approximation, and costs a couple of dot products.
	 *
	 * <p>Hidden streamers are included on purpose: their icon must still be clickable, or
	 * there would be no way to bring them back.
	 */
	@Nullable
	public static UUID targetedStreamer() {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.level == null || minecraft.player == null) {
			return null;
		}

		Camera camera = minecraft.gameRenderer.mainCamera();
		Vec3 eye = camera.position();
		Vec3 look = minecraft.player.getLookAngle();
		Vector3f right = new Vector3f(camera.leftVector()).negate();

		UUID best = null;
		double bestDistance = Double.MAX_VALUE;

		for (ClientRelay.KnownBroadcast broadcast : ClientRelay.broadcasts()) {
			if (broadcast.groupOnly()) {
				continue;
			}
			UUID streamer = broadcast.streamer();
			AbstractClientPlayer player = playerOf(streamer);
			if (player == null || player == minecraft.player) {
				continue;
			}

			Vec3 at = iconCentre(player, right);
			Vec3 toIcon = at.subtract(eye);
			double along = toIcon.dot(look);
			if (along <= 0 || along * along > VIEW_DISTANCE * VIEW_DISTANCE) {
				continue;
			}

			double missBy = toIcon.subtract(look.scale(along)).length();
			if (missBy <= SIZE / 2f && along < bestDistance) {
				bestDistance = along;
				best = streamer;
			}
		}
		return best;
	}

	/**
	 * Where the icon sits: name tag height, offset left by half the name's width so the two
	 * sit side by side however long the name happens to be.
	 */
	private static Vec3 iconCentre(AbstractClientPlayer player, Vector3f right) {
		Minecraft minecraft = Minecraft.getInstance();
		float partial = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);

		double x = player.xo + (player.getX() - player.xo) * partial;
		double y = player.yo + (player.getY() - player.yo) * partial + player.getBbHeight() + NAME_TAG_HEIGHT;
		double z = player.zo + (player.getZ() - player.zo) * partial;

		float nameHalfWidth = minecraft.font.width(player.getDisplayName()) * NAME_TAG_SCALE / 2f;
		float offset = nameHalfWidth + GAP + SIZE / 2f;

		return new Vec3(x - right.x * offset, y, z - right.z * offset);
	}

	@Nullable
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

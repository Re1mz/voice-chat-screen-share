package io.github.re1mz.screenshare.client.mixin;

import io.github.re1mz.screenshare.client.PlacementController;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Makes Escape leave cinema placement instead of opening the pause menu.
 *
 * <p>Placement happens in the world, not in a screen, so the streamer can still aim by looking.
 * That leaves Escape doing its normal thing — opening pause — which is exactly the key the
 * design wants for ending placement. Catching the pause here turns the first Escape into
 * "finish placing" and lets the next one pause as usual.
 */
@Mixin(Minecraft.class)
public class PauseMixin {

	@Inject(method = "pauseGame", at = @At("HEAD"), cancellable = true)
	private void voiceChatScreenShare$endPlacement(boolean pauseOnly, CallbackInfo info) {
		if (PlacementController.isEditing()) {
			PlacementController.finish();
			info.cancel();
		}
	}
}

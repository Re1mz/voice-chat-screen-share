package io.github.re1mz.screenshare.client.mixin;

import io.github.re1mz.screenshare.client.render.HeadIconRenderer;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lets a right click land on a broadcast icon instead of on the world behind it.
 *
 * <p>A mixin rather than one of the interaction events, because those fire only once the game
 * has already decided what was clicked — a block, an entity, thin air — and the icon is none
 * of those. Catching the click before that decision is the only way to reach it wherever the
 * player happens to be aiming.
 */
@Mixin(Minecraft.class)
public class UseItemMixin {

	@Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
	private void voiceChatScreenShare$useBroadcastIcon(CallbackInfo info) {
		if (HeadIconRenderer.handleUseClick()) {
			info.cancel();
		}
	}
}

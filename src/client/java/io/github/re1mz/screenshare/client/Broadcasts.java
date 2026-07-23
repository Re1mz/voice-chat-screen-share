package io.github.re1mz.screenshare.client;

import io.github.re1mz.screenshare.client.gui.ConfirmBroadcastScreen;
import net.minecraft.client.Minecraft;

/** The one place the public-broadcast confirmation is enforced, for the menu and the key bind. */
public final class Broadcasts {

	private Broadcasts() {
	}

	/**
	 * Starts or stops a public broadcast, asking first before starting.
	 *
	 * <p>Stopping never asks. Starting always does — including switching over from a group
	 * broadcast, since that is a move from a chosen few to everyone.
	 */
	public static void togglePublic() {
		if (LocalBroadcast.isLive() && !LocalBroadcast.isGroupOnly()) {
			LocalBroadcast.stop();
			return;
		}
		Minecraft.getInstance().setScreenAndShow(
				new ConfirmBroadcastScreen(() -> LocalBroadcast.request(false)));
	}
}

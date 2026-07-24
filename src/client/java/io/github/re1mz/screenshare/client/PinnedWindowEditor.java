package io.github.re1mz.screenshare.client;

import io.github.re1mz.screenshare.client.RemoteBroadcasts.ViewMode;
import java.util.List;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;

/**
 * Lets the pinned windows be moved, resized and closed, but only while the inventory is open.
 *
 * <p>They have to be adjustable somewhere, and it cannot be during play: the mouse is busy looking
 * around. The inventory is a screen the player already opens constantly, where the mouse is a
 * cursor and the HUD is still drawn behind — so the windows are visible and reachable at once,
 * with nothing new to learn.
 */
public final class PinnedWindowEditor {

	private static boolean dragging;
	private static boolean resizing;
	private static int grabOffsetX;
	private static int grabOffsetY;

	private static volatile boolean editingScreenOpen;

	private PinnedWindowEditor() {
	}

	public static boolean isEditable() {
		return editingScreenOpen && !RemoteBroadcasts.watchingIn(ViewMode.WINDOW).isEmpty();
	}

	public static void register() {
		PinnedWindowSettings.load();

		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (!(screen instanceof InventoryScreen)) {
				return;
			}
			editingScreenOpen = true;
			ScreenEvents.remove(screen).register(closed -> {
				editingScreenOpen = false;
				dragging = false;
				resizing = false;
			});

			ScreenMouseEvents.allowMouseClick(screen).register((s, event) -> {
				if (event.button() != 0 || !isEditable()) {
					return true;
				}
				return !onClick((int) event.x(), (int) event.y());
			});

			ScreenMouseEvents.allowMouseDrag(screen).register((s, event, deltaX, deltaY) -> {
				if (!dragging && !resizing) {
					return true;
				}
				continueDrag((int) event.x(), (int) event.y());
				return false;
			});

			ScreenMouseEvents.allowMouseRelease(screen).register((s, event) -> {
				if (!dragging && !resizing) {
					return true;
				}
				dragging = false;
				resizing = false;
				return false;
			});
		});
	}

	/** @return true if the click landed on a window and should not reach the inventory */
	private static boolean onClick(int mouseX, int mouseY) {
		List<PinnedWindowRegion.Window> windows = PinnedWindowRegion.layout();

		// Close crosses first: they sit inside a window, so they must win over dragging it.
		for (PinnedWindowRegion.Window window : windows) {
			if (window.inCloseCorner(mouseX, mouseY)) {
				RemoteBroadcasts.unwatch(window.streamer());
				return true;
			}
		}

		for (PinnedWindowRegion.Window window : windows) {
			if (window.inResizeCorner(mouseX, mouseY)) {
				resizing = true;
				return true;
			}
			if (window.contains(mouseX, mouseY)) {
				dragging = true;
				grabOffsetX = mouseX - window.left();
				grabOffsetY = mouseY - window.top();
				return true;
			}
		}
		return false;
	}

	private static void continueDrag(int mouseX, int mouseY) {
		if (resizing) {
			PinnedWindowSettings.resizeTo(mouseX - PinnedWindowSettings.x());
		} else {
			PinnedWindowSettings.moveTo(mouseX - grabOffsetX, mouseY - grabOffsetY);
		}
	}
}

package io.github.re1mz.screenshare.client;

import io.github.re1mz.screenshare.client.RemoteBroadcasts.ViewMode;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;

/**
 * Lets the pinned window be dragged and resized, but only while the inventory is open.
 *
 * <p>The window has to be movable somewhere, and it cannot be during play: the mouse is busy
 * looking around. The inventory is a screen the player already opens constantly, where the mouse
 * is a cursor and the HUD is still drawn behind — so the window is visible and reachable at the
 * same time, with nothing new to learn.
 */
public final class PinnedWindowEditor {

	/** Grab area in the bottom-right corner that resizes instead of moving. */
	public static final int HANDLE = 8;

	private static boolean dragging;
	private static boolean resizing;
	private static int grabOffsetX;
	private static int grabOffsetY;

	private PinnedWindowEditor() {
	}

	public static boolean isEditable() {
		// Only worth showing the handles when there is a window to adjust.
		return editingScreenOpen && !RemoteBroadcasts.watchingIn(ViewMode.WINDOW).isEmpty();
	}

	private static volatile boolean editingScreenOpen;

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
				return !beginDrag((int) event.x(), (int) event.y());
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

	/** @return true if the click landed on the window and should not reach the inventory */
	private static boolean beginDrag(int mouseX, int mouseY) {
		int left = PinnedWindowRegion.left();
		int top = PinnedWindowRegion.top();
		int width = PinnedWindowSettings.width();
		int height = PinnedWindowRegion.height();

		boolean inside = mouseX >= left && mouseX < left + width && mouseY >= top && mouseY < top + height;
		if (!inside) {
			return false;
		}

		// The bottom-right corner resizes; anywhere else moves.
		resizing = mouseX >= left + width - HANDLE && mouseY >= top + height - HANDLE;
		dragging = !resizing;
		grabOffsetX = mouseX - left;
		grabOffsetY = mouseY - top;
		return true;
	}

	private static void continueDrag(int mouseX, int mouseY) {
		if (resizing) {
			PinnedWindowSettings.resizeTo(mouseX - PinnedWindowRegion.left());
		} else {
			PinnedWindowSettings.moveTo(mouseX - grabOffsetX, mouseY - grabOffsetY);
		}
	}
}

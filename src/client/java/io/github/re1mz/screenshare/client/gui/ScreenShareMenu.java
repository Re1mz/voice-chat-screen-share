package io.github.re1mz.screenshare.client.gui;

import io.github.re1mz.screenshare.VoiceChatScreenShare;
import io.github.re1mz.screenshare.client.Broadcasts;
import io.github.re1mz.screenshare.client.LocalBroadcast;
import io.github.re1mz.screenshare.client.LocalBroadcast.DisplayMode;
import io.github.re1mz.screenshare.client.PlacementController;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.SpriteIconButton;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * The mod's control panel, built from vanilla widgets so it looks like the rest of the game,
 * the same choice Simple Voice Chat's own screens make.
 *
 * <p>Icon buttons carry a fixed sprite, so when a press changes what an icon should show the
 * whole panel is rebuilt. Rebuilding a handful of buttons is instant and keeps every button
 * honest without threading live state through custom widgets.
 */
public class ScreenShareMenu extends PanelScreen {

	/** Icon is 16, plus three pixels of margin each side. */
	private static final int ICON_BUTTON = 22;
	/** Generous spacing between the icon buttons — the panel has room to breathe. */
	private static final int GAP = 16;
	private static final int WIDE_HEIGHT = 20;
	private static final int WIDE_GAP = 12;
	private static final int ROW_WIDTH = ICON_BUTTON * 4 + GAP * 3;
	private static final int WIDE_WIDTH = (ROW_WIDTH - WIDE_GAP) / 2;

	public ScreenShareMenu() {
		super(Component.translatable("screen.voice-chat-screen-share.menu"));
	}

	@Override
	protected void init() {
		layoutPanel(ROW_WIDTH, ICON_BUTTON + WIDE_GAP + WIDE_HEIGHT);

		int left = contentLeft();
		int top = contentTop();

		boolean live = LocalBroadcast.isLive();
		boolean group = LocalBroadcast.isGroupOnly();
		boolean cinema = LocalBroadcast.displayMode() == DisplayMode.CINEMA;

		addRenderableWidget(iconButton(left, top,
				live && !group ? "broadcast_on" : "broadcast", "broadcast",
				() -> reopenAfter(Broadcasts::togglePublic)));

		addRenderableWidget(iconButton(left + (ICON_BUTTON + GAP), top,
				live && group ? "group_on" : "group", "group",
				() -> reopenAfter(() -> LocalBroadcast.request(true))));

		addRenderableWidget(iconButton(left + (ICON_BUTTON + GAP) * 2, top,
				cinema ? "mode_cinema" : "mode_eye", "display_mode",
				() -> reopenAfter(ScreenShareMenu::switchDisplayMode)));

		SpriteIconButton placement = iconButton(left + (ICON_BUTTON + GAP) * 3, top,
				"placement", "placement", this::startPlacement);
		// Placement only means anything in cinema mode; disabled otherwise, greyed by vanilla.
		placement.active = cinema;
		addRenderableWidget(placement);

		int wideTop = top + ICON_BUTTON + WIDE_GAP;
		addRenderableWidget(Button.builder(
						Component.translatable("screen.voice-chat-screen-share.list"),
						b -> minecraft.setScreenAndShow(new GroupListScreen(this)))
				.bounds(left, wideTop, WIDE_WIDTH, WIDE_HEIGHT)
				.build());

		addRenderableWidget(Button.builder(
						Component.translatable("screen.voice-chat-screen-share.quality"),
						b -> minecraft.setScreenAndShow(new QualityScreen(this)))
				.bounds(left + WIDE_WIDTH + WIDE_GAP, wideTop, WIDE_WIDTH, WIDE_HEIGHT)
				.build());
	}

	private SpriteIconButton iconButton(int x, int y, String sprite, String nameKey, Runnable onPress) {
		SpriteIconButton button = SpriteIconButton.builder(
						Component.translatable("screen.voice-chat-screen-share.button." + nameKey),
						b -> onPress.run(), true)
				.sprite(sprite(sprite), 16, 16)
				.size(ICON_BUTTON, ICON_BUTTON)
				.withTootip()
				.build();
		button.setPosition(x, y);
		return button;
	}

	/** Runs an action, then rebuilds so every icon reflects the new state. */
	private void reopenAfter(Runnable action) {
		action.run();
		rebuildWidgets();
	}

	/** Toggles the display mode, and drops the cinema screen fresh in front on switching to it. */
	private static void switchDisplayMode() {
		LocalBroadcast.toggleDisplayMode();
		if (LocalBroadcast.displayMode() == DisplayMode.CINEMA) {
			PlacementController.resetInFront();
		}
	}

	private void startPlacement() {
		// Placement takes over the world and the scroll wheel, so the menu must close, and it
		// closes all the way to the game rather than back to nothing to place against.
		PlacementController.begin();
		minecraft.setScreenAndShow(null);
	}

	private static Identifier sprite(String name) {
		return VoiceChatScreenShare.id(name);
	}
}

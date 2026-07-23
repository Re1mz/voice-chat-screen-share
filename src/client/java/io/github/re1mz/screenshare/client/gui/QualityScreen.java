package io.github.re1mz.screenshare.client.gui;

import io.github.re1mz.screenshare.client.LocalBroadcast;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Picks resolution and frame rate on two separate axes: heights down the left, frame rates
 * down the right, the way the sketch lays them out. The current choice on each axis is greyed
 * so it reads as already selected.
 */
public class QualityScreen extends PanelScreen {

	private static final int[] HEIGHTS = {480, 720, 1080};
	private static final int[] RATES = {15, 30};
	private static final int BUTTON = 20;
	private static final int COL_WIDTH = 70;
	private static final int COL_GAP = 12;
	private static final int GAP = 4;

	private final Screen parent;

	public QualityScreen(Screen parent) {
		super(Component.translatable("screen.voice-chat-screen-share.quality"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		int rows = HEIGHTS.length;
		int contentHeight = rows * BUTTON + (rows - 1) * GAP + GAP * 2 + BUTTON;
		layoutPanel(COL_WIDTH * 2 + COL_GAP, contentHeight);

		int currentHeight = LocalBroadcast.targetHeight();
		int currentRate = LocalBroadcast.fps();

		int leftX = contentLeft();
		int rightX = contentLeft() + COL_WIDTH + COL_GAP;
		int top = contentTop();

		for (int i = 0; i < HEIGHTS.length; i++) {
			int h = HEIGHTS[i];
			Button button = Button.builder(Component.literal(h + "p"), b -> choose(h, currentRate))
					.bounds(leftX, top + i * (BUTTON + GAP), COL_WIDTH, BUTTON)
					.build();
			button.active = h != currentHeight;
			addRenderableWidget(button);
		}

		for (int i = 0; i < RATES.length; i++) {
			int r = RATES[i];
			Button button = Button.builder(Component.literal(r + " fps"), b -> choose(currentHeight, r))
					.bounds(rightX, top + i * (BUTTON + GAP), COL_WIDTH, BUTTON)
					.build();
			button.active = r != currentRate;
			addRenderableWidget(button);
		}

		// Desktop audio on or off. The label carries the current state so the toggle is obvious.
		boolean audioOn = LocalBroadcast.isAudioEnabled();
		Component audioLabel = Component.translatable("screen.voice-chat-screen-share.audio")
				.append(": ")
				.append(Component.translatable(audioOn
						? "screen.voice-chat-screen-share.audio.on"
						: "screen.voice-chat-screen-share.audio.off"));
		addRenderableWidget(Button.builder(audioLabel, b -> {
					LocalBroadcast.setAudioEnabled(!audioOn);
					rebuildWidgets();
				})
				.bounds(rightX, top + RATES.length * (BUTTON + GAP), COL_WIDTH, BUTTON)
				.build());

		int backTop = top + rows * (BUTTON + GAP) + GAP;
		addRenderableWidget(Button.builder(Component.translatable("gui.back"), b -> onClose())
				.bounds(contentLeft(), backTop, contentWidth(), BUTTON)
				.build());
	}

	private void choose(int height, int rate) {
		LocalBroadcast.setQuality(height, rate);
		rebuildWidgets();
	}

	@Override
	public void onClose() {
		minecraft.setScreenAndShow(parent);
	}
}

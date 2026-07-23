package io.github.re1mz.screenshare.client.gui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/**
 * Asked before a public broadcast starts, every time.
 *
 * <p>Sharing a whole screen to strangers is the one thing this mod does that cannot be taken
 * back — a password, a private message, a notification caught mid-frame is already gone. A
 * deliberate yes each time is cheap next to that. Group broadcasts skip this: a group is people
 * you already chose to talk to.
 */
public class ConfirmBroadcastScreen extends PanelScreen {

	private static final int WIDTH = 220;
	private static final int BUTTON_HEIGHT = 20;
	private static final int LINE = 11;
	private static final int LINES = 3;

	private final Runnable onConfirm;

	public ConfirmBroadcastScreen(Runnable onConfirm) {
		super(Component.translatable("screen.voice-chat-screen-share.confirm.title"));
		this.onConfirm = onConfirm;
	}

	@Override
	protected void init() {
		layoutPanel(WIDTH, LINES * LINE + 6 + BUTTON_HEIGHT);

		int left = contentLeft();
		int buttonsTop = contentTop() + LINES * LINE + 6;
		int half = (WIDTH - 4) / 2;

		addRenderableWidget(Button.builder(
						Component.translatable("screen.voice-chat-screen-share.confirm.go"),
						b -> {
							onConfirm.run();
							minecraft.setScreenAndShow(null);
						})
				.bounds(left, buttonsTop, half, BUTTON_HEIGHT)
				.build());

		addRenderableWidget(Button.builder(
						Component.translatable("screen.voice-chat-screen-share.confirm.cancel"),
						b -> onClose())
				.bounds(left + half + 4, buttonsTop, half, BUTTON_HEIGHT)
				.build());
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		super.extractBackground(graphics, mouseX, mouseY, delta);

		int left = contentLeft();
		int y = contentTop();
		for (int i = 1; i <= LINES; i++) {
			Component line = Component.translatable("screen.voice-chat-screen-share.confirm.line" + i);
			graphics.text(font, line, left, y, 0xFF404040, false);
			y += LINE;
		}
	}

	@Override
	public void onClose() {
		// Cancelling drops straight back to the game rather than into a menu, so a mistaken
		// keypress costs one Escape, not a hunt back out.
		minecraft.setScreenAndShow(null);
	}
}

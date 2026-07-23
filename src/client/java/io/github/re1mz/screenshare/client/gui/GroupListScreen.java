package io.github.re1mz.screenshare.client.gui;

import io.github.re1mz.screenshare.VoiceChatScreenShare;
import io.github.re1mz.screenshare.client.RemoteBroadcasts;
import io.github.re1mz.screenshare.client.RemoteBroadcasts.ViewMode;
import io.github.re1mz.screenshare.client.net.ClientRelay;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.gui.components.SpriteIconButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;

/**
 * The people in your voice group who are broadcasting. Each row shows the player's face and
 * name, with two buttons on the right: watch filling the window, or watch pinned in a corner.
 *
 * <p>Group broadcasts have no world icon by design — they are meant to be watched here rather
 * than floating in front of everyone — so this list is the only way to reach them.
 */
public class GroupListScreen extends PanelScreen {

	private static final int ROW = 24;
	private static final int ROW_GAP = 3;
	private static final int ICON = 20;
	private static final int GAP = 4;
	private static final int HEAD = 16;
	private static final int WIDTH = 220;

	private final Screen parent;
	private final List<Row> rows = new ArrayList<>();
	private boolean empty;

	/** A drawn row: face and name are painted, the two buttons are real widgets. */
	private record Row(UUID streamer, int x, int y) {}

	public GroupListScreen(Screen parent) {
		super(Component.translatable("screen.voice-chat-screen-share.group_list"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		rows.clear();
		List<ClientRelay.KnownBroadcast> group = ClientRelay.broadcasts().stream()
				.filter(ClientRelay.KnownBroadcast::groupOnly)
				.toList();
		empty = group.isEmpty();

		int count = Math.max(1, group.size());
		layoutPanel(WIDTH, count * (ROW + ROW_GAP) + ROW_GAP + ROW);

		int left = contentLeft();
		int top = contentTop();

		for (int i = 0; i < group.size(); i++) {
			UUID streamer = group.get(i).streamer();
			int rowY = top + i * (ROW + ROW_GAP);
			rows.add(new Row(streamer, left, rowY));

			int buttonY = rowY + (ROW - ICON) / 2;
			int fullX = left + WIDTH - (ICON + GAP) - ICON;
			int windowX = left + WIDTH - ICON;

			addRenderableWidget(watchButton(fullX, buttonY, "watch_fullscreen", "fullscreen", streamer, ViewMode.FULLSCREEN));
			addRenderableWidget(watchButton(windowX, buttonY, "watch_window", "window", streamer, ViewMode.WINDOW));
		}

		int backTop = top + count * (ROW + ROW_GAP) + ROW_GAP;
		addRenderableWidget(Button.builder(Component.translatable("gui.back"), b -> onClose())
				.bounds(left, backTop, WIDTH, ROW)
				.build());
	}

	private SpriteIconButton watchButton(int x, int y, String sprite, String nameKey, UUID streamer, ViewMode mode) {
		SpriteIconButton button = SpriteIconButton.builder(
						Component.translatable("screen.voice-chat-screen-share.watch." + nameKey),
						b -> watch(streamer, mode), true)
				.sprite(VoiceChatScreenShare.id(sprite), 16, 16)
				.size(ICON, ICON)
				.withTootip()
				.build();
		button.setPosition(x, y);
		return button;
	}

	private void watch(UUID streamer, ViewMode mode) {
		RemoteBroadcasts.watch(streamer, mode);
		if (mode == ViewMode.FULLSCREEN) {
			minecraft.setScreenAndShow(new FullscreenViewer(streamer));
		} else {
			// Pinned windows show over the game, so get out of the menus to see them.
			minecraft.setScreenAndShow(null);
		}
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		// Panel and title first, then the rows, so the watch buttons — drawn later with the
		// widgets — land on top of the row plates instead of being hidden under them.
		super.extractBackground(graphics, mouseX, mouseY, delta);

		if (empty) {
			Component text = Component.translatable("screen.voice-chat-screen-share.no_group_broadcasts");
			graphics.text(font, text, (width - font.width(text.getString())) / 2, contentTop() + 8, 0xFF404040, false);
			return;
		}

		for (Row row : rows) {
			// Row plate, so each entry reads as its own strip like the sketch.
			graphics.fill(row.x() - 2, row.y() - 1, row.x() + WIDTH + 2, row.y() + ROW + 1, 0xFF2A2A2E);

			AbstractClientPlayer player = playerOf(row.streamer());
			int headY = row.y() + (ROW - HEAD) / 2;
			if (player != null) {
				PlayerFaceExtractor.extractRenderState(graphics, player.getSkin(), row.x() + 4, headY, HEAD);
			} else {
				graphics.fill(row.x() + 4, headY, row.x() + 4 + HEAD, headY + HEAD, 0xFF555555);
			}

			String name = nameOf(row.streamer());
			graphics.text(font, Component.literal(name), row.x() + 4 + HEAD + 6, row.y() + (ROW - 8) / 2, 0xFFFFFFFF, false);
		}
	}

	private AbstractClientPlayer playerOf(UUID streamer) {
		if (minecraft != null && minecraft.level != null) {
			for (AbstractClientPlayer player : minecraft.level.players()) {
				if (player.getUUID().equals(streamer)) {
					return player;
				}
			}
		}
		return null;
	}

	private String nameOf(UUID streamer) {
		AbstractClientPlayer player = playerOf(streamer);
		if (player != null) {
			return player.getName().getString();
		}
		return streamer.toString().substring(0, 8);
	}

	@Override
	public void onClose() {
		minecraft.setScreenAndShow(parent);
	}
}

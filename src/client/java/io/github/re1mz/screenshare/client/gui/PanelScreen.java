package io.github.re1mz.screenshare.client.gui;

import io.github.re1mz.screenshare.VoiceChatScreenShare;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * A screen with a bordered panel and a title above the content, the boxed look Simple Voice
 * Chat's screens use.
 *
 * <p>The panel is a nine-slice sprite: its corners stay fixed while the edges and middle
 * stretch, so one small texture fits a panel of any size. Drawn in {@link #extractBackground},
 * which the game calls before the widgets, so buttons land on top of the box rather than under
 * it. Subclasses work out how big their content is, call {@link #layoutPanel}, then place
 * widgets relative to {@link #contentLeft()} and {@link #contentTop()}.
 */
public abstract class PanelScreen extends Screen {

	protected static final int PADDING = 10;
	protected static final int TITLE_HEIGHT = 16;

	private static final Identifier PANEL = VoiceChatScreenShare.id("panel");
	private static final int TITLE_COLOUR = 0xFF404040;

	private int panelLeft;
	private int panelTop;
	private int panelWidth;
	private int panelHeight;

	protected PanelScreen(Component title) {
		super(title);
	}

	/** Centres a panel big enough to hold content of this size, plus the title and padding. */
	protected void layoutPanel(int contentWidth, int contentHeight) {
		panelWidth = contentWidth + PADDING * 2;
		panelHeight = TITLE_HEIGHT + contentHeight + PADDING * 2;
		panelLeft = (width - panelWidth) / 2;
		panelTop = (height - panelHeight) / 2;
	}

	protected int contentLeft() {
		return panelLeft + PADDING;
	}

	protected int contentTop() {
		return panelTop + PADDING + TITLE_HEIGHT;
	}

	protected int contentWidth() {
		return panelWidth - PADDING * 2;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		super.extractBackground(graphics, mouseX, mouseY, delta);

		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, PANEL, panelLeft, panelTop, panelWidth, panelHeight);

		int titleWidth = font.width(title.getString());
		// No shadow: a drop shadow on dark title text over a light panel just smears the letters.
		graphics.text(font, title, panelLeft + (panelWidth - titleWidth) / 2, panelTop + PADDING / 2 + 2, TITLE_COLOUR, false);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}

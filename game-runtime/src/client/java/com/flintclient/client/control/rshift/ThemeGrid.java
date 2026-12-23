package com.flintclient.client.control.rshift;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.MenuTheme;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;

/**
 * Settings › Theme's themes (1.0.9, in the kit's look): one card per theme Flint and the Flint app share, each a small picture of
 * the menu in that theme's own colours (the page behind, a card, the accent), its name and a few words; the one in use carries
 * the selected ring and a check. A pick shows at once, here and in the app ({@code ThemeSync}), as on today's Theme page. Two
 * to four columns by the room there is, 16 apart; a last row that is short shares the whole width (no empty cell). A card is as
 * tall as its picture, its name 12 under it and its note, with 16 below (D74). Render thread; no allocation while painting.
 */
final class ThemeGrid extends Node {
	/** The picture's height. */
	private static final float SWATCH_H = 36;
	/** Between cards, and the grid's own inset in its card. */
	private static final float GAP = Ds.S16;

	ThemeGrid() {
		for (MenuTheme.Look look : MenuTheme.Look.values()) {
			add(new Tile(look));
		}
	}

	/** The menu takes the pick, and the Flint app with it (one theme everywhere). */
	static void use(MenuTheme.Look look) {
		MenuTheme now = ControlState.settings().menuTheme();
		if (now.look() == look) {
			return;
		}
		ControlState.settings().setMenuTheme(now.withLook(look));
		com.flintclient.client.control.ThemeSync.chosenInGame(look);
	}

	private int columns(float width) {
		return width >= 440 ? 4 : width >= 300 ? 3 : 2;
	}

	private float tileWidth(float width, int cols) {
		return (width - 2 * GAP - (cols - 1) * GAP) / cols;
	}

	/** A card's height at width {@code tw}: its note on two lines on every card when one of them needs two (rows stay even). */
	private float tileHeight(float tw) {
		Canvas c = measure();
		int lines = 1;
		for (int i = 0; i < childCount(); i++) {
			if (child(i) instanceof Tile t) {
				lines = Math.max(lines, t.noteLines(c, tw));
			}
		}
		return Tile.PAD + SWATCH_H + Ds.S12 + DsType.lineHeight(DsType.LABEL) + lines * DsType.lineHeight(DsType.CAPTION) + Ds.S16;
	}

	@Override
	public float prefHeight(float width) {
		int cols = columns(width);
		int rows = (childCount() + cols - 1) / cols;
		return GAP * 2 + rows * tileHeight(tileWidth(width, cols)) + Math.max(0, rows - 1) * GAP;
	}

	@Override
	protected void layout() {
		int cols = columns(w);
		int count = childCount();
		float th = tileHeight(tileWidth(w, cols));
		for (int i = 0; i < count; i++) {
			int row = i / cols;
			int col = i % cols;
			// The last row's cards share the whole width when it is short (7 themes in 4 columns: 4, then 3 a little wider).
			int inRow = Math.min(cols, count - row * cols);
			float tw = tileWidth(w, inRow);
			child(i).setBounds(x + GAP + col * (tw + GAP), y + GAP + row * (th + GAP), tw, th);
		}
	}

	/** One theme: its picture, name and words; pressed, it becomes the theme. */
	private static final class Tile extends Node {
		private final MenuTheme.Look look;
		private final TextLine name;
		private final TextLine note;
		/** The note on two lines (split at the space nearest its middle), for a card too narrow for it on one. */
		private final TextLine noteFirst;
		private final TextLine noteSecond;

		Tile(MenuTheme.Look look) {
			this.look = look;
			this.name = DsType.line(DsType.LABEL, look.label());
			String text = look.note();
			this.note = DsType.line(DsType.CAPTION, text);
			int split = -1;
			for (int i = 0; i < text.length(); i++) {
				if (text.charAt(i) == ' ' && (split < 0 || Math.abs(i - text.length() / 2) < Math.abs(split - text.length() / 2))) {
					split = i;
				}
			}
			this.noteFirst = DsType.line(DsType.CAPTION, split < 0 ? text : text.substring(0, split));
			this.noteSecond = DsType.line(DsType.CAPTION, split < 0 ? "" : text.substring(split + 1));
			name(look.label() + " theme");
			tooltip(look.label() + ": " + look.note());
		}

		/** The picture's inset in the card. */
		static final float PAD = Ds.S8;

		private boolean inUse() {
			return ControlState.settings().menuTheme().look() == look;
		}

		/** The note's lines in a card {@code tw} wide: one, or two when it doesn't fit. */
		int noteLines(Canvas c, float tw) {
			return c.width(note) / c.unitScale() <= tw - 2 * PAD || noteSecond.text().isEmpty() ? 1 : 2;
		}

		@Override
		public String narration() {
			return accessibleName() + ", " + look.note() + (inUse() ? ", in use" : "");
		}

		@Override
		public boolean interactive() {
			return true;
		}

		@Override
		public boolean focusable() {
			return true;
		}

		@Override
		public boolean mouseDown(float mx, float my, int button) {
			return button == Kit.LEFT_BUTTON;
		}

		@Override
		public void mouseUp(float mx, float my, int button) {
			if (button == Kit.LEFT_BUTTON && containsPoint(mx, my)) {
				activate();
			}
		}

		@Override
		public void activate() {
			use(look);
		}

		@Override
		protected void paint(Canvas c) {
			boolean on = inUse();
			float r = Ds.rCard();
			int edge = on ? DsTheme.LINE_FOCUS : hover > 0.01F ? DsTheme.mix(DsTheme.LINE, DsTheme.LINE_FOCUS, hover) : DsTheme.LINE;
			DsPaint.surface(c, x, y, w, h, r, DsTheme.SURFACE_2, edge);
			// The picture: the theme's page with a card and its accent, in the theme's own colours (a preview, not tokens).
			float pad = PAD;
			float pw = w - 2 * pad;
			float ph = SWATCH_H;
			DsPaint.surface(c, x + pad, y + pad, pw, ph, Ds.rControl(), 0xFF000000 | look.background, 0xFF000000 | look.surface4);
			float cardW = pw * 0.56F;
			DsPaint.surface(c, x + pad + Ds.S8, y + pad + Ds.S8, cardW, ph - 2 * Ds.S8, Ds.rTag(), 0xFF000000 | look.surface2, 0);
			DsPaint.surface(c, x + pad + Ds.S12, y + pad + Ds.S12, cardW * 0.6F, Ds.S4, Ds.S4, 0xFF000000 | look.ink, 0);
			float pill = Ds.S24;
			DsPaint.surface(c, x + pad + pw - Ds.S8 - pill, y + pad + ph / 2 - Ds.S12 / 2, pill, Ds.S12, Ds.PILL, 0xFF000000 | look.accent, 0);
			float textTop = y + pad + ph;
			float room = w - 2 * pad - (on ? Ds.ICON_SM + Ds.S8 : 0);
			// The name 12 under the picture (its line's top), the note right under it (D74).
			float nameTop = textTop + Ds.S12;
			float nameY = nameTop + DsType.lineHeight(DsType.LABEL) / 2;
			DsPaint.text(c, name, x + pad, nameY, room, DsTheme.TEXT);
			float noteW = w - 2 * pad;
			float noteY = nameTop + DsType.lineHeight(DsType.LABEL) + DsType.lineHeight(DsType.CAPTION) / 2;
			if (noteLines(c, w) == 1) {
				DsPaint.text(c, note, x + pad, noteY, noteW, DsTheme.TEXT_3);
			} else {
				DsPaint.text(c, noteFirst, x + pad, noteY, noteW, DsTheme.TEXT_3);
				DsPaint.text(c, noteSecond, x + pad, noteY + DsType.lineHeight(DsType.CAPTION), noteW, DsTheme.TEXT_3);
			}
			if (on) {
				DsIcons.drawCentered(c, DsIcon.CHECK, x + w - pad - Ds.ICON_SM / 2, nameY, Ds.ICON_SM, DsTheme.ACCENT_TEXT);
			}
		}

		@Override
		protected void paintOver(Canvas c) {
			if (inUse()) {
				// The equipped ring, as the kit's DsCard draws it (accent rule: the selected/equipped ring).
				int x0 = c.px(x);
				int y0 = c.px(y);
				c.ring(x0, y0, c.px(x + w) - x0, c.px(y + h) - y0, c.px(Ds.rCard()), Math.max(2, c.px(1)), DsTheme.ACCENT_MARK);
			}
			DsPaint.focusRing(c, x, y, w, h, Ds.rCard(), focus);
		}
	}
}

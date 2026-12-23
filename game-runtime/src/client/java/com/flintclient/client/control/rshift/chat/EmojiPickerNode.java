package com.flintclient.client.control.rshift.chat;

import com.flintclient.client.module.social.chat.EmojiData;
import com.flintclient.client.module.social.chat.EmojiPrefs;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.EmojiAtlas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsSearch;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The emoji picker for the in-game chat (popover content, about 300 × 300 px): a search field, a row of group tabs (Recently
 * used and the app's nine groups, each shown by its first emoji), the grid of the group (or of the search's results), and the
 * skin-tone swatches. A pick goes to {@code onPick} as the emoji with the player's tone and is remembered as recent
 * ({@link EmojiPrefs}). Same list, groups, names and tones as the Flint app's picker. Silent (no click sounds).
 */
public final class EmojiPickerNode extends Node {
	/** A grid cell, and the emoji's side inside it (units): 40 and 28 px at 1080p, grown with the 12-20 type ramp. */
	static final float CELL = 20;
	static final float EMOJI = 14;
	static final float TAB = 18;
	static final float TONE = 13;
	/** The picker's content width (units): nine cells and the padding either side, so the nine group tabs fit in one row. */
	public static final float WIDTH = 9 * CELL + Ds.S16;
	static final int SEARCH_LIMIT = 120;
	private static final String[] GROUP_NAMES = {"Smileys & emotion", "People & body", "Animals & nature", "Food & drink", "Travel & places", "Activities",
		"Objects", "Symbols", "Flags"};
	/** Each group's tab: an icon from the kit's own set in the text colours (never a colour emoji: a symbol tab read as a cash machine). */
	private static final com.flintclient.client.ui.kit.ds.DsIcon[] GROUP_ICONS = {com.flintclient.client.ui.kit.ds.DsIcon.MOOD_SMILE,
		com.flintclient.client.ui.kit.ds.DsIcon.USER, com.flintclient.client.ui.kit.ds.DsIcon.PAW, com.flintclient.client.ui.kit.ds.DsIcon.APPLE,
		com.flintclient.client.ui.kit.ds.DsIcon.WORLD, com.flintclient.client.ui.kit.ds.DsIcon.TROPHY, com.flintclient.client.ui.kit.ds.DsIcon.BULB,
		com.flintclient.client.ui.kit.ds.DsIcon.HEART, com.flintclient.client.ui.kit.ds.DsIcon.FLAG};
	private static final String[] TONE_NAMES = {"Default", "Light", "Medium-light", "Medium", "Medium-dark", "Dark"};
	/** The tone swatches' colours (the Fitzpatrick modifiers as most emoji fonts draw them); 0 is the default yellow. */
	private static final int[] TONE_COLORS = {0xFFFFC83D, 0xFFF7DECE, 0xFFF3D2A2, 0xFFD5AB88, 0xFFAF7E57, 0xFF7C533E};

	private final Consumer<String> onPick;
	private final DsSearch search;
	private final TextLine heading = new TextLine(DsType.CAPTION, "");
	private final TextLine none = new TextLine(DsType.BODY, "No emoji found");
	private final TextLine toneLabel = new TextLine(DsType.CAPTION, "Skin tone");
	private final List<EmojiData.Emoji> shown = new ArrayList<>();
	/** -1: Recently used; 0-8: a group. */
	private int tab;
	private String query = "";
	private float scrollY;
	private int hoverCell = -1;

	public EmojiPickerNode(Consumer<String> onPick) {
		this.onPick = onPick;
		search = add(new DsSearch("Search emoji"));
		search.onChange(text -> {
			query = text == null ? "" : text;
			scrollY = 0;
			refill();
		});
		tab = EmojiPrefs.recents().isEmpty() ? 0 : -1;
		refill();
		name("Emoji");
	}

	private void refill() {
		namedCell = -1;
		shown.clear();
		EmojiData data = EmojiData.get();
		if (!query.isBlank()) {
			shown.addAll(data.search(query, SEARCH_LIMIT));
			heading.set("Results");
			return;
		}
		if (tab < 0) {
			for (String e : EmojiPrefs.recents()) {
				EmojiData.Emoji found = data.of(e);
				if (found != null) {
					shown.add(found);
				}
			}
			heading.set("Recently used");
		} else {
			List<String> groups = EmojiData.GROUPS;
			shown.addAll(data.group(groups.get(Math.min(tab, groups.size() - 1))));
			heading.set(GROUP_NAMES[Math.min(tab, GROUP_NAMES.length - 1)]);
		}
	}

	@Override
	public float prefWidth() {
		return WIDTH;
	}

	/** The rows of the grid shown at once (the rest scrolls). */
	static final int GRID_ROWS = 3;

	@Override
	public float prefHeight(float width) {
		// Search, the group tabs, the heading, three rows of the grid, the tone row: each from its own height.
		float searchH = search.prefHeight(Math.max(0, width - Ds.S16));
		return Ds.S8 + searchH + Ds.S8 + TAB + Ds.S8 + headingH() + GRID_ROWS * CELL + Ds.S8 + footH() + Ds.S8;
	}

	/** The heading's band ("Smileys & emotion"): one caption line. */
	private static float headingH() {
		return DsType.lineHeight(DsType.CAPTION);
	}

	/** The bottom row: the tone swatches beside "Skin tone" (or the hovered emoji's name), whichever is taller. */
	private static float footH() {
		return Math.max(TONE, DsType.lineHeight(DsType.CAPTION));
	}

	/** The bottom row's top. */
	private float footTop() {
		return y + h - Ds.S8 - footH();
	}

	/** The tone swatches' top (centred in the bottom row). */
	private float toneTop() {
		return footTop() + (footH() - TONE) / 2;
	}

	@Override
	protected void layout() {
		search.setBounds(x + Ds.S8, y + Ds.S8, w - Ds.S16, search.prefHeight(w - Ds.S16));
	}

	private float tabsTop() {
		return search.bottom() + Ds.S8;
	}

	private float gridTop() {
		return tabsTop() + TAB + Ds.S8 + headingH();
	}

	private float gridBottom() {
		return footTop() - Ds.S8;
	}

	private int columns() {
		return Math.max(1, (int) ((w - Ds.S16) / CELL));
	}

	@Override
	public boolean interactive() {
		return true;
	}

	@Override
	public boolean scroll(float mx, float my, double amount) {
		int rows = (shown.size() + columns() - 1) / columns();
		float max = Math.max(0, rows * CELL - (gridBottom() - gridTop()));
		scrollY = Math.max(0, Math.min(max, scrollY + com.flintclient.client.ui.kit.WheelStep.distance(amount, wheelNotch(), gridBottom() - gridTop())));
		return true;
	}

	@Override
	public boolean mouseDown(float mx, float my, int button) {
		if (button != 0) {
			return false;
		}
		// Group tabs.
		float tabsTop = tabsTop();
		if (my >= tabsTop && my < tabsTop + TAB) {
			int i = (int) ((mx - x - Ds.S8) / TAB);
			if (i >= 0 && i <= GROUP_NAMES.length) {
				tab = i - 1;
				query = "";
				search.setText("");
				scrollY = 0;
				refill();
			}
			return false;
		}
		// Tones.
		float toneTop = toneTop();
		if (my >= toneTop && my < toneTop + TONE) {
			float left = x + w - Ds.S8 - 6 * (TONE + 2);
			int i = (int) ((mx - left) / (TONE + 2));
			if (mx >= left && i >= 0 && i < 6) {
				EmojiPrefs.setTone(i);
			}
			return false;
		}
		int cell = cellAt(mx, my);
		if (cell >= 0 && cell < shown.size()) {
			EmojiData.Emoji e = shown.get(cell);
			String picked = EmojiData.shown(e, EmojiPrefs.tone());
			EmojiPrefs.use(picked);
			onPick.accept(picked);
		}
		return false;
	}

	private int cellAt(float mx, float my) {
		float top = gridTop();
		if (my < top || my >= gridBottom() || mx < x + Ds.S8) {
			return -1;
		}
		int col = (int) ((mx - x - Ds.S8) / CELL);
		if (col >= columns()) {
			return -1;
		}
		int row = (int) ((my - top + scrollY) / CELL);
		return row * columns() + col;
	}

	@Override
	public String narration() {
		return "Emoji picker, " + heading.text();
	}

	@Override
	protected void paint(Canvas c) {
		int tone = EmojiPrefs.tone();
		EmojiData data = EmojiData.get();
		// Tabs: Recently used, then each group's icon, all in the kit's icon set and text colours.
		float tabsTop = tabsTop();
		for (int i = 0; i <= GROUP_NAMES.length; i++) {
			float tx = x + Ds.S8 + i * TAB;
			boolean selected = query.isBlank() && tab == i - 1;
			if (selected) {
				DsPaint.surface(c, tx, tabsTop, TAB, TAB, Ds.rTag(), DsTheme.SELECTED, DsTheme.LINE_FOCUS);
			}
			com.flintclient.client.ui.kit.ds.DsIcon icon = i == 0 ? com.flintclient.client.ui.kit.ds.DsIcon.CLOCK : GROUP_ICONS[Math.min(i - 1, GROUP_ICONS.length - 1)];
			com.flintclient.client.ui.kit.ds.DsIcons.drawCentered(c, icon, tx + TAB / 2, tabsTop + TAB / 2, Ds.ICON_16, selected ? DsTheme.TEXT : DsTheme.TEXT_3);
		}
		DsPaint.text(c, heading, x + Ds.S8, tabsTop + TAB + Ds.S8 + headingH() / 2, w - Ds.S16, DsTheme.TEXT_3);
		// The grid (clipped to its band by skipping rows outside it).
		float top = gridTop();
		float bottom = gridBottom();
		int cols = columns();
		float mx = screen() == null ? -1 : screen().mouseX();
		float my = screen() == null ? -1 : screen().mouseY();
		hoverCell = containsPoint(mx, my) ? cellAt(mx, my) : -1;
		if (shown.isEmpty()) {
			DsPaint.text(c, none, x + Ds.S8, top + CELL, w - Ds.S16, DsTheme.TEXT_3);
		}
		for (int i = 0; i < shown.size(); i++) {
			float cy = top + (i / cols) * CELL - scrollY;
			if (cy < top - 0.01F || cy + CELL > bottom + 0.01F) {
				continue;
			}
			float cx = x + Ds.S8 + (i % cols) * CELL;
			if (i == hoverCell) {
				DsPaint.surface(c, cx, cy, CELL, CELL, Ds.rTag(), DsTheme.HOVER, DsTheme.HOVER);
			}
			drawEmoji(c, EmojiData.shownCell(shown.get(i), tone), cx + (CELL - EMOJI) / 2, cy + (CELL - EMOJI) / 2, EMOJI, 255);
		}
		// Skin tone swatches, bottom right; the hovered emoji's name bottom left (both centred in the bottom row).
		float toneTop = toneTop();
		float footCy = footTop() + footH() / 2;
		float left = x + w - Ds.S8 - 6 * (TONE + 2);
		if (hoverCell >= 0 && hoverCell < shown.size()) {
			if (hoverCell != namedCell) {
				namedCell = hoverCell;
				hoverName.set(shown.get(hoverCell).name());
			}
			DsPaint.text(c, hoverName, x + Ds.S8, footCy, left - x - Ds.S16, DsTheme.TEXT_2);
		} else {
			namedCell = -1;
			DsPaint.text(c, toneLabel, x + Ds.S8, footCy, left - x - Ds.S16, DsTheme.TEXT_3);
		}
		for (int i = 0; i < 6; i++) {
			float sx = left + i * (TONE + 2);
			DsPaint.surface(c, sx + 1, toneTop + 1, TONE - 2, TONE - 2, Ds.PILL, TONE_COLORS[i], i == tone ? DsTheme.LINE_FOCUS : DsTheme.LINE);
			if (i == tone) {
				DsPaint.focusRing(c, sx + 1, toneTop + 1, TONE - 2, TONE - 2, Ds.PILL, 1);
			}
		}
	}

	private final TextLine hoverName = new TextLine(DsType.CAPTION, "");
	private int namedCell = -1;

	/** The name a tone swatch says (for a tooltip host). */
	public static String toneName(int tone) {
		return TONE_NAMES[Math.max(0, Math.min(5, tone))];
	}

	private static void drawEmoji(Canvas c, int cell, float ux, float uy, float sizeUnits, int alpha) {
		EmojiAtlas.draw(c, cell, c.px(ux), c.px(uy), c.px(ux + sizeUnits) - c.px(ux), alpha);
	}
}

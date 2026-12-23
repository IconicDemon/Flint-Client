package com.flintclient.client.ui.screen;

import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ScrollView;
import com.flintclient.client.ui.kit.Wrap;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIconButton;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsScreen;
import com.flintclient.client.ui.kit.ds.DsScroll;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import com.flintclient.client.util.FlintCredits;
import com.flintclient.client.util.FlintInfo;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Flint's credits (Utilities › Credits; 1.0.9, the owner-eye pass of 12-20): one panel with Flint's real mark (the kit's
 * {@link Canvas#mark}, in the theme's colours), name, version and maker, its license and that it isn't an official Minecraft
 * product, then every credited work ({@link FlintCredits}) as ONE column: each section's title over its rows (name · license ·
 * who made it). The license column is a fixed width and never wraps ("OFL 1.1", "MPL 2.0"); a name or maker too long for its
 * column wraps, never leaving one word alone on its last line. Minecraft's own trademark note ends the list. Minecraft's Credits
 * and Attribution screen is one button away (top right). The table scrolls (wheel, drag, the bar at the panel's right edge);
 * Esc or the close button goes back. Silent, as every Flint page screen (sound map). Platform-free: the same file on every
 * line.
 */
public final class FlintCreditsScreen extends DsScreen {
	/** The panel's widest, in units (the design picture's 1320 px at 1080p). */
	static final float PANEL_MAX_W = 660;
	/** The inner padding: the mark, the text and the table start this far in. */
	static final float PAD = Ds.S40;
	/** Under this panel width the padding shrinks (a small window keeps its table wide enough). */
	static final float COMPACT_BELOW = 480;
	static final float PAD_COMPACT = Ds.S24;
	/** A one-line row: 52 px at 1080p, the first line's centre 26 px down. */
	static final float ROW_H = 26;
	static final float SECTION_H = 24;
	static final float SECTION_GAP = Ds.S24;
	/** The license column: wide enough for "Mozilla Public License 2.0" shortened to "MPL 2.0", "The Unlicense", "CC BY-SA 4.0". */
	static final float LICENSE_W = 100;
	/** The bar sits this far in from the panel's right edge. */
	static final float BAR_EDGE = Ds.S8;
	/** A last line is never one word alone: the wrap narrows (down to this share of its width) until it isn't. */
	static final float BALANCE_MIN = 0.72F;

	private final @Nullable Object parent;
	private final TextLine product = DsType.line(DsType.HEADLINE, FlintCredits.PRODUCT);
	private final TextLine version = DsType.line(DsType.BODY, "Version " + FlintInfo.flintVersion() + " · " + FlintCredits.CREATOR);
	private @Nullable Panel panel;

	public FlintCreditsScreen(@Nullable Object parent) {
		super("Credits", 320, 240);
		this.parent = parent;
	}

	/** Opens Flint's credits over the screen shown now (Esc returns to it). */
	public static void open() {
		MenuHost.show(new FlintCreditsScreen(com.flintclient.client.platform.HostScreen.current()));
	}

	/** American spelling everywhere on this page ("license"), whatever the data says. */
	static String spelled(String text) {
		return text.replace("licence", "license").replace("Licence", "License");
	}

	/** The intro in plain sentences: spelled, and the semicolon (a wide gap in the UI font) made a full stop. */
	static String sentences(String text) {
		return spelled(text).replace("; every", ". Every");
	}

	/**
	 * A license as its column shows it: the short, standard name of the long ones ("SIL Open Font License 1.1" is "OFL 1.1"),
	 * so the column never wraps; the rest as they are.
	 */
	static String shortLicense(String license) {
		return switch (license) {
			case "SIL Open Font License 1.1" -> "OFL 1.1";
			case "Mozilla Public License 2.0" -> "MPL 2.0";
			case "Apache License 2.0" -> "Apache 2.0";
			case "BSD 3-Clause License" -> "BSD 3-Clause";
			case "MIT License" -> "MIT";
			case "ISC License" -> "ISC";
			default -> spelled(license);
		};
	}

	/** Words on {@code line}: whether it holds more than one. */
	static boolean severalWords(String line) {
		return line.trim().indexOf(' ') > 0;
	}

	@Override
	protected void build(Node root) {
		panel = root.add(new Panel());
	}

	@Override
	protected void layoutContent(float width, float height) {
		if (panel != null) {
			float side = Math.min(Ds.S48, Math.max(Ds.S16, width * 0.03F));
			float pw = Math.min(PANEL_MAX_W, width - 2 * side);
			float top = Math.min(45, Math.max(Ds.S16, height * 0.083F));
			panel.setBounds((width - pw) / 2, top, pw, height - 2 * top);
		}
	}

	@Override
	protected void finishClose() {
		if (hostIsShown()) {
			hostShow(parent);
		} else {
			super.finishClose();
		}
	}

	/** Wrap widths that leave no word alone on a last line, worked out once per wrap, width and scale. */
	private static final class Balance {
		private final Map<Wrap, int[]> cache = new IdentityHashMap<>();

		/** The width (pixels) to wrap {@code wrap} at, at most {@code maxPx}. */
		int px(Wrap wrap, Canvas c, int maxPx) {
			int[] hit = cache.get(wrap);
			if (hit != null && hit[0] == maxPx && hit[1] == Float.floatToIntBits(c.unitScale())) {
				return hit[2];
			}
			int best = maxPx;
			List<TextLine> lines = wrap.lines(c, maxPx);
			if (lines.size() >= 2 && !severalWords(lines.get(lines.size() - 1).text())) {
				int count = lines.size();
				for (float k = 0.96F; k >= BALANCE_MIN; k -= 0.04F) {
					int px = Math.max(1, Math.round(maxPx * k));
					List<TextLine> tried = wrap.lines(c, px);
					if (tried.size() > count) {
						break;
					}
					if (severalWords(tried.get(tried.size() - 1).text())) {
						best = px;
						break;
					}
				}
			}
			cache.put(wrap, new int[] {maxPx, Float.floatToIntBits(c.unitScale()), best});
			return best;
		}
	}

	private final Balance balance = new Balance();

	/** {@code wrap} painted {@code widthUnits} wide at most, no word alone on its last line. */
	private void paintBalanced(Canvas c, Wrap wrap, float x, float y, float widthUnits, int argb) {
		List<TextLine> shown = wrap.lines(c, balance.px(wrap, c, Math.max(1, c.px(widthUnits))));
		float pitch = wrap.lineHeight();
		for (int i = 0; i < shown.size(); i++) {
			TextLine line = shown.get(i);
			int center = c.px(y + pitch * i + pitch / 2);
			c.text(line, c.px(x), c.baselineFor(line, center), argb);
		}
	}

	/** {@code wrap}'s line count at {@code widthUnits}, balanced. */
	private int linesBalanced(Canvas c, Wrap wrap, float widthUnits) {
		int max = Math.max(1, c.px(widthUnits));
		return wrap.lines(c, balance.px(wrap, c, max)).size();
	}

	/** The panel: the header (mark, name, version, the two buttons), the license, and the scrolling table. */
	private final class Panel extends Node {
		private final DsButton minecraft;
		private final DsIconButton close;
		private final Wrap license = new Wrap(DsType.BODY, sentences(FlintCredits.LICENSE) + " " + FlintCredits.NOT_OFFICIAL);
		private final DsScroll scroll;
		private final Table table;
		private float pad = PAD;

		Panel() {
			minecraft = add(new DsButton("Minecraft's Credits and Attribution", DsButton.Kind.SECONDARY, () -> {
				Object screen = MenuHost.minecraftCreditsScreen(FlintCreditsScreen.this);
				if (screen != null) {
					MenuHost.show(screen);
				}
			}));
			minecraft.name("Minecraft's Credits and Attribution");
			close = add(new DsIconButton(DsIcon.X, "Close (Esc)", FlintCreditsScreen.this::closeRequested));
			Table table = new Table();
			table.name("Credits list");
			this.table = table;
			scroll = add(new DsScroll(table));
			// The list ends on a clean line at the panel's padding, no fade.
			scroll.fade(false);
		}

		@Override
		protected void layout() {
			pad = w < COMPACT_BELOW ? PAD_COMPACT : PAD;
			close.setBounds(x + w - pad - Ds.H_MD, y + pad, Ds.H_MD, Ds.H_MD);
			// The header's text keeps at least half the panel; the button's label is cut short (…) before it.
			float bw = Math.min(minecraft.prefWidth(), Math.max(Ds.H_MD * 3, w * 0.5F - pad - Ds.H_MD));
			minecraft.setBounds(close.x() - Ds.S8 - bw, y + pad, bw, Ds.H_MD);
			Canvas m = measure();
			int lines = linesBalanced(m, license, w - 2 * pad);
			float top = licenseTop() + lines * license.lineHeight() + Ds.S24;
			float viewH = Math.max(Ds.ROW, y + h - Ds.S24 - top);
			// The table lines up with the license and the close button; when it scrolls, the bar sits at the panel's right edge
			// (BAR_EDGE in), and the table keeps its width (the room between it and the bar is the table's own).
			float tw = w - 2 * pad;
			// DsScroll keeps its gutter whether or not the list overflows, so the view always reaches the bar's place.
			float viewW = w - pad - BAR_EDGE;
			table.barRoom = Math.max(0, viewW - ScrollView.GUTTER - tw);
			scroll.setBounds(x + pad, top, viewW, viewH);
		}

		private float licenseTop() {
			return y + pad + Ds.H_MD + Ds.S24;
		}

		@Override
		protected void paint(Canvas c) {
			DsPaint.elevation(c, x, y, w, h, Ds.rPanel(), 3);
			DsPaint.surface(c, x, y, w, h, Ds.rPanel(), DsTheme.SURFACE_1, DsTheme.LINE);
			// Flint's real mark (the kit's, in the theme's colours: an ink core on light themes), then the name and the version.
			c.mark(c.px(x + pad), c.px(y + pad), c.px(Ds.H_MD), 1.0F);
			float tx = x + pad + Ds.H_MD + Ds.S12;
			float limit = minecraft.x() - Ds.S16 - tx;
			DsPaint.text(c, product, tx, y + pad + 7, limit, DsTheme.TEXT);
			DsPaint.text(c, version, tx, y + pad + 21, limit, DsTheme.TEXT_2);
			paintBalanced(c, license, x + pad, licenseTop(), w - 2 * pad, DsTheme.TEXT_2);
		}
	}

	/** The credited works, one column: each section's title over its rows; then Minecraft's note. */
	private final class Table extends Node {
		private final List<Cell> cells = new ArrayList<>();
		private final Wrap minecraftNote = new Wrap(DsType.CAPTION, FlintCredits.MINECRAFT);
		/** Where each was put at {@link #placedFor}: top (units from the table's top) and height. */
		private final List<Placed> placed = new ArrayList<>();
		private float placedFor = -1;
		private int placedScale = -1;
		private float nameW;
		private float licenseW;
		private float byW;
		private float noteTop;
		private float total;
		/** Room kept right of the table while it scrolls (between it and the bar). */
		float barRoom;

		/** A section's title (only {@code title}), or a credited work's three cells. */
		private record Cell(@Nullable TextLine title, @Nullable Wrap name, @Nullable TextLine license, @Nullable Wrap by) {
		}

		private record Placed(Cell cell, float top, float height, boolean lastInSection) {
		}

		Table() {
			for (FlintCredits.Section section : FlintCredits.SECTIONS) {
				cells.add(new Cell(DsType.line(DsType.STRONG, spelled(section.title())), null, null, null));
				for (FlintCredits.Entry e : section.entries()) {
					cells.add(new Cell(null, new Wrap(DsType.LABEL, e.name()), DsType.line(DsType.CAPTION, shortLicense(e.license())),
						e.by() == null ? null : new Wrap(DsType.CAPTION, spelled(e.by()))));
				}
			}
		}

		@Override
		public float prefHeight(float width) {
			place(measure(), width - barRoom);
			return total;
		}

		/** Places every cell for {@code width} (again only when the width or the scale changes). */
		private void place(Canvas c, float width) {
			if (width == placedFor && Float.floatToIntBits(c.unitScale()) == placedScale) {
				return;
			}
			placedFor = width;
			placedScale = Float.floatToIntBits(c.unitScale());
			placed.clear();
			licenseW = width < 360 ? 80 : LICENSE_W;
			nameW = Math.max(80, (width - licenseW) * 0.42F);
			byW = Math.max(40, width - nameW - licenseW);
			float y0 = 0;
			for (int i = 0; i < cells.size(); i++) {
				Cell cell = cells.get(i);
				if (cell.name() == null) {
					y0 += i > 0 ? SECTION_GAP : 0;
					placed.add(new Placed(cell, y0, SECTION_H, false));
					y0 += SECTION_H;
					continue;
				}
				boolean last = i + 1 == cells.size() || cells.get(i + 1).name() == null;
				float rh = rowHeight(c, cell);
				placed.add(new Placed(cell, y0, rh, last));
				y0 += rh;
			}
			noteTop = y0 + Ds.S24;
			total = noteTop + linesBalanced(c, minecraftNote, width) * minecraftNote.lineHeight() + Ds.S16;
		}

		/** A row's height: one line's 22 units, more where a cell wraps (its first line stays on the row's line). */
		private float rowHeight(Canvas c, Cell cell) {
			float extra = extra(c, cell.name(), nameW - Ds.S12);
			extra = Math.max(extra, extra(c, cell.by(), byW));
			return ROW_H + extra;
		}

		private float extra(Canvas c, @Nullable Wrap wrap, float widthUnits) {
			if (wrap == null) {
				return 0;
			}
			return Math.max(0, linesBalanced(c, wrap, widthUnits) - 1) * wrap.lineHeight();
		}

		@Override
		protected void paint(Canvas c) {
			float tw = w - barRoom;
			place(c, tw);
			// Only the rows inside the scroll view are drawn.
			Node view = parent();
			float viewTop = view != null ? view.y() : Float.NEGATIVE_INFINITY;
			float viewBottom = view != null ? view.bottom() : Float.POSITIVE_INFINITY;
			for (Placed p : placed) {
				float top = y + p.top();
				if (top + p.height() < viewTop || top > viewBottom) {
					continue;
				}
				Cell cell = p.cell();
				if (cell.name() == null) {
					// A section's title, in title case and the body ink (readable on every theme), and the line under it.
					if (cell.title() != null) {
						DsPaint.text(c, cell.title(), x, top + SECTION_H / 2 - 1, tw, DsTheme.TEXT);
					}
					DsPaint.divider(c, x, top + SECTION_H - 1, tw, DsTheme.LINE_STRONG);
					continue;
				}
				paintCell(c, cell.name(), x, top, nameW - Ds.S12, DsTheme.TEXT);
				if (cell.license() != null) {
					DsPaint.text(c, cell.license(), x + nameW, top + ROW_H / 2, licenseW - Ds.S8, DsTheme.TEXT_2);
				}
				if (cell.by() != null) {
					paintCell(c, cell.by(), x + nameW + licenseW, top, byW, DsTheme.TEXT_2);
				}
				if (!p.lastInSection()) {
					DsPaint.divider(c, x, top + p.height() - 1, tw, DsTheme.LINE);
				}
			}
			paintBalanced(c, minecraftNote, x, y + noteTop, tw, DsTheme.TEXT_2);
		}

		/** A cell's wrapped text, its first line centred on the row's line (13 units down). */
		private void paintCell(Canvas c, @Nullable Wrap wrap, float x0, float top, float widthUnits, int argb) {
			if (wrap != null) {
				paintBalanced(c, wrap, x0, top + ROW_H / 2 - wrap.lineHeight() / 2, widthUnits, argb);
			}
		}
	}
}

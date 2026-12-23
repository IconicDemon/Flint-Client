package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.FlintFonts;
import com.flintclient.client.render.FontFace;
import com.flintclient.client.render.ScaledFont;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Pressable;
import org.jspecify.annotations.Nullable;

/**
 * Tabs, three ways: {@link Style#UNDERLINE} (top tabs: the active one in full ink over a 2 px accent line that slides to it),
 * {@link Style#PILL} (sub-tabs: the active one on a raised pill), {@link Style#NAV} (a sidebar: 36 px items, icon and label, the
 * active one filled with a 3 px accent mark at its left). Each tab is a focusable control; a change plays the page cue.
 */
public class DsTabs extends Node {
	@FunctionalInterface
	public interface Listener {
		void selected(int index);
	}

	public enum Style {
		UNDERLINE,
		PILL,
		NAV,
		/** The top bar's tabs (direction A): as tall as the bar, 16 px padding, the active one in full ink over a 2 px accent line
		 * at the bar's bottom edge, inset 16 px. */
		TOPBAR
	}

	/** A status dot after a label, in units (6 px). */
	private static final float DOT = 3;
	/** A count badge after a label: 22 px tall around the 8-unit caption (12-20 ramp), its slot always 28 px wide ("9+" fits), so the row never moves. */
	private static final float BADGE_H = 11;
	private static final float BADGE_SLOT = 14;
	/** A side-nav item (48 px at 1080p) and one with a caption line under its label (68 px): label and caption lines plus A's padding. */
	static final float NAV_ITEM = 24;
	static final float NAV_CAPTIONED = 34;
	/** The pill style's selection mark (32 px). */
	private static final float PILL_MARK = 16;
	/** The top bar's labels when the full size doesn't fit (13 px capitals at 1080p, against the label's 14). */
	static final FontFace TOPBAR_SMALL = ScaledFont.exact(FlintFonts.KIT_MEDIUM, 9.3F);
	private final Tab[] tabs;
	private int selected;
	private final @Nullable Listener listener;
	private Style style = Style.UNDERLINE;
	/** Units taken off each side of every tab's padding when the row is narrower than it wants (down to 4 px a side). */
	private float squeeze;
	private final DsMotion.Tween mark;
	private boolean sound = true;
	/** Whether any tab has a caption ({@link #captions}): NAV items grow to two lines. */
	private boolean hasCaptions;
	/** The top bar's padding each side of a label, in units ({@link #fitTopBar}); 16 px until the bar says otherwise. */
	private float topPad = Ds.S16;
	/** Whether the top bar's labels are in {@link #TOPBAR_SMALL}. */
	private boolean topSmall;

	public DsTabs(String[] labels, int selected, @Nullable Listener listener) {
		this.tabs = new Tab[labels.length];
		for (int i = 0; i < labels.length; i++) {
			tabs[i] = add(new Tab(i, labels[i]));
		}
		this.selected = Math.max(0, Math.min(labels.length - 1, selected));
		this.listener = listener;
		this.mark = new DsMotion.Tween(this.selected).cubic();
	}

	public DsTabs style(Style style) {
		this.style = style;
		invalidate();
		return this;
	}

	/**
	 * The top bar's fit ({@link DsTopBar}): {@code pad} units each side of every label and, when {@code small}, the smaller
	 * label face. A top bar's tab is never cut short: the bar picks a fit its labels take whole.
	 */
	void fitTopBar(float pad, boolean small) {
		if (pad != topPad || small != topSmall) {
			topPad = pad;
			topSmall = small;
			invalidate();
		}
	}

	/** Each tab's width without its padding (label, icon, count, dot), in units, in the label face or the small one. */
	float[] contentWidths(boolean small) {
		float[] out = new float[tabs.length];
		for (int i = 0; i < tabs.length; i++) {
			out[i] = tabs[i].contentWidth(small);
		}
		return out;
	}

	public DsTabs icons(DsIcon @Nullable [] icons) {
		for (int i = 0; i < tabs.length; i++) {
			tabs[i].icon = icons != null && i < icons.length ? icons[i] : null;
		}
		invalidate();
		return this;
	}

	/**
	 * A second line under each NAV label ("Dec 17, 2026" under "1.0.8 · The Winter Update"), in the caption face and a quieter
	 * ink; null (or a null entry) for none. NAV items with captions are 52 px tall.
	 */
	public DsTabs captions(String @org.jspecify.annotations.Nullable [] captions) {
		hasCaptions = false;
		for (int i = 0; i < tabs.length; i++) {
			String text = captions != null && i < captions.length ? captions[i] : null;
			tabs[i].caption = text == null || text.isEmpty() ? null : new TextLine(DsType.CAPTION, text);
			hasCaptions |= tabs[i].caption != null;
		}
		invalidate();
		return this;
	}

	/** A count after each label (tx-4); negative hides it. */
	public DsTabs counts(int @Nullable [] counts) {
		for (int i = 0; i < tabs.length; i++) {
			int n = counts != null && i < counts.length ? counts[i] : -1;
			tabs[i].count = n < 0 ? null : new TextLine(DsType.CAPTION, Integer.toString(n));
		}
		invalidate();
		return this;
	}

	/**
	 * A count badge after tab {@code index}'s label (unread messages and requests waiting): the kit's accent chip with the
	 * number, "9+" past nine. Its slot is kept from the first call on, shown or not ({@code 0} shows nothing there), so the tab
	 * row never shifts when it comes and goes; a negative count gives the slot up.
	 */
	public DsTabs badge(int index, int count) {
		if (index >= 0 && index < tabs.length && tabs[index].badge != count) {
			boolean resize = (tabs[index].badge < 0) != (count < 0);
			tabs[index].badge = count;
			tabs[index].badgeText = count > 0 ? new TextLine(DsType.CAPTION, count > 9 ? "9+" : Integer.toString(count)) : null;
			if (resize) {
				invalidate();
			}
		}
		return this;
	}

	/** A small dot after tab {@code index}'s label in {@code argb} (Social's online dot); 0 hides it. */
	public DsTabs dot(int index, int argb) {
		if (index >= 0 && index < tabs.length && tabs[index].dot != argb) {
			boolean resize = (tabs[index].dot == 0) != (argb == 0);
			tabs[index].dot = argb;
			if (resize) {
				invalidate();
			}
		}
		return this;
	}

	/** Whether changing tab plays the page cue (on by default). */
	public DsTabs sound(boolean on) {
		this.sound = on;
		return this;
	}

	public int selected() {
		return selected;
	}

	public Node tab(int index) {
		return tabs[index];
	}

	/**
	 * The accent line (or the nav's fill and mark) glides to {@code index} over {@link DsMotion#markMillis} for the distance (120 ms
	 * a step to 180 ms from four), ease-out cubic, about a frame along on the press frame; at once under reduced motion.
	 */
	private void moveMark(int index) {
		if (DsMotion.reduced()) {
			mark.snap(index);
		} else {
			int millis = DsMotion.markMillis(index - mark.value());
			mark.to(index, millis).lead(DsMotion.markLead(millis));
		}
	}

	/**
	 * Where the mark is drawn now as a share (0..1) of the way from where its glide began to its tab: x and width (or y) then go
	 * straight from the one to the other on that curve, never through the tabs between (review 12-22, round 3: the line stretched
	 * to the width of a tab it passed).
	 */
	private float markShare(float at) {
		float span = mark.target() - mark.from();
		return Math.abs(span) < 1.0E-4F ? 1 : DsMotion.clamp01((at - mark.from()) / span);
	}

	/** The left (units) of a tab at a fractional index (a glide restarted midway starts there). */
	private float tabX(float index) {
		int lo = Math.max(0, Math.min(tabs.length - 1, (int) Math.floor(index)));
		int hi = Math.min(tabs.length - 1, lo + 1);
		float f = DsMotion.clamp01(index - lo);
		return tabs[lo].x() + (tabs[hi].x() - tabs[lo].x()) * f;
	}

	/** The width (units) of a tab at a fractional index. */
	private float tabW(float index) {
		int lo = Math.max(0, Math.min(tabs.length - 1, (int) Math.floor(index)));
		int hi = Math.min(tabs.length - 1, lo + 1);
		float f = DsMotion.clamp01(index - lo);
		return tabs[lo].width() + (tabs[hi].width() - tabs[lo].width()) * f;
	}

	/** The top (units) of a nav item at a fractional index. */
	private float tabY(float index) {
		int lo = Math.max(0, Math.min(tabs.length - 1, (int) Math.floor(index)));
		int hi = Math.min(tabs.length - 1, lo + 1);
		float f = DsMotion.clamp01(index - lo);
		return tabs[lo].y() + (tabs[hi].y() - tabs[lo].y()) * f;
	}

	/**
	 * How selected tab {@code index} looks now (0..1): the picked tab at once.
	 */
	private float markAt(int index) {
		// Review 12-22: the picked tab's label lights on the press frame (the click must show at once) while the line glides; the
		// tab left goes back to rest at once too, so two labels are never lit together.
		return index == selected ? 1 : 0;
	}

	/** Selects {@code index} without telling the listener (the page changed elsewhere). */
	public void setSelected(int index) {
		if (index >= 0 && index < tabs.length) {
			selected = index;
			moveMark(index);
		}
	}

	private void choose(int index) {
		if (index == selected || !enabled()) {
			return;
		}
		selected = index;
		moveMark(index);
		if (sound) {
			DsSound.page();
		}
		if (listener != null) {
			listener.selected(index);
		}
	}

	private float itemHeight() {
		return style == Style.NAV ? (hasCaptions ? NAV_CAPTIONED : NAV_ITEM) : style == Style.PILL ? Ds.H_MD : style == Style.TOPBAR ? Math.max(h, DsTopBar.HEIGHT) : Ds.H_LG;
	}

	@Override
	public float prefWidth() {
		if (style == Style.NAV) {
			return w;
		}
		float total = 0;
		for (int i = 0; i < tabs.length; i++) {
			total += tabs[i].prefWidth() + (i > 0 ? gap() : 0);
		}
		return total;
	}

	private float gap() {
		return style == Style.UNDERLINE ? Ds.S24 : style == Style.TOPBAR ? 0 : Ds.S4;
	}

	@Override
	public float prefHeight(float width) {
		return style == Style.NAV ? tabs.length * (itemHeight() + Ds.S4) - Ds.S4 : style == Style.TOPBAR ? DsTopBar.HEIGHT : itemHeight();
	}

	@Override
	protected void layout() {
		float ih = itemHeight();
		if (style == Style.NAV) {
			float cy = y;
			for (Tab tab : tabs) {
				tab.setBounds(x, cy, w, ih);
				cy += ih + Ds.S4;
			}
		} else {
			squeeze = 0;
			if (style == Style.PILL && tabs.length > 0) {
				float natural = prefWidth();
				if (natural > w) {
					squeeze = Math.min(Ds.S16 - Ds.S4, (natural - w) / (2 * tabs.length));
				}
			}
			float cx = x;
			for (Tab tab : tabs) {
				float tw = tab.prefWidth() - 2 * squeeze;
				tab.setBounds(cx, y + (h - ih) / 2, tw, ih);
				cx += tw + gap();
			}
		}
	}

	/**
	 * A hand-over between two of Flint's screens (KitScreen.handoff: Home to Cosmetics, Social back to Home): the top bar's
	 * labels fade in over {@link #HANDOVER_LABELS} ms (from {@link DsMotion#PAGE_IN_FROM}, no movement) and its accent line
	 * glides from where the bar left drew it, as a tab change inside one menu does (review 12-22: the swap was a cut).
	 */
	private static final int HANDOVER_LABELS = 90;
	/** Where the last top bar drew its accent line (pixels; width 0: none yet), and the one a hand-over glides from. */
	private static int paintedMarkX;
	private static int paintedMarkW;
	private int fromMarkX;
	private int fromMarkW;
	private long handoverSeen;

	/** The hand-over running on this bar's screen, ms since it began; -1 none (or not a top bar). */
	private float handoverMillis() {
		com.flintclient.client.ui.kit.KitScreen s = style == Style.TOPBAR ? screen() : null;
		long at = s != null ? s.switchStartNanos() : 0;
		if (at == 0 || DsMotion.reduced()) {
			return -1;
		}
		if (at != handoverSeen) {
			handoverSeen = at;
			fromMarkX = paintedMarkX;
			fromMarkW = paintedMarkW;
		}
		return Math.max(0, (com.flintclient.client.platform.Clock.nanos() - at) / 1.0E6F);
	}

	@Override
	protected void paintChildren(Canvas c) {
		float ms = handoverMillis();
		if (ms < 0 || ms >= HANDOVER_LABELS) {
			super.paintChildren(c);
			return;
		}
		float in = DsMotion.PAGE_IN_FROM + (1 - DsMotion.PAGE_IN_FROM) * DsMotion.easeOutCubic(ms / HANDOVER_LABELS);
		float previous = c.opacity();
		c.setOpacity(previous * in);
		try {
			super.paintChildren(c);
		} finally {
			c.setOpacity(previous);
		}
	}

	@Override
	protected void paintOver(Canvas c) {
		if (tabs.length == 0) {
			return;
		}
		float at = mark.value();
		float e = markShare(at);
		float from = mark.from();
		float to = mark.target();
		Tab a = tabs[Math.max(0, Math.min(tabs.length - 1, Math.round(to)))];
		if (style == Style.UNDERLINE || style == Style.TOPBAR) {
			float inset = style == Style.TOPBAR ? topPad : 0;
			// From the tab the glide began at straight to the picked one, x and width on the same curve.
			float mx = tabX(from) + (tabX(to) - tabX(from)) * e + inset;
			float mw = tabW(from) + (tabW(to) - tabW(from)) * e - 2 * inset;
			int thick = Math.max(2, c.px(1));
			int y0 = style == Style.TOPBAR ? c.px(a.bottom()) - thick : c.px(a.bottom() - 1);
			int x0 = c.px(mx);
			int x1 = c.px(mx + mw);
			if (style == Style.TOPBAR) {
				float ms = handoverMillis();
				if (ms >= 0 && fromMarkW > 0) {
					// From the bar left's line to this one's (a long glide's 180 ms ease-out cubic, about a frame along on the first frame).
					float h = DsMotion.markAt(ms, DsMotion.MARK_MAX);
					x0 = Math.round(fromMarkX + (x0 - fromMarkX) * h);
					x1 = Math.round(fromMarkX + fromMarkW + (x1 - fromMarkX - fromMarkW) * h);
				}
				paintedMarkX = x0;
				paintedMarkW = x1 - x0;
			}
			c.fill(x0, y0, x1, y0 + thick, DsTheme.ACCENT_MARK);
		} else if (style == Style.NAV) {
			// The accent mark rides on the fill (paint): the same tween, centred on it all the way.
			float my = tabY(from) + (tabY(to) - tabY(from)) * e;
			float mh = PILL_MARK;
			int x0 = c.px(a.x());
			int y0 = c.px(my + (a.height() - mh) / 2);
			int pw = Math.max(3, c.px(1.5F));
			c.roundRect(x0, y0, pw, c.px(my + (a.height() + mh) / 2) - y0, pw / 2, DsTheme.ACCENT_MARK);
		}
	}

	/** NAV: the selected fill, under the items, gliding with the accent mark (one tween; the picked label lights at once). */
	@Override
	protected void paint(Canvas c) {
		if (style != Style.NAV || tabs.length == 0) {
			return;
		}
		float at = mark.value();
		float e = markShare(at);
		float from = mark.from();
		float to = mark.target();
		Tab a = tabs[Math.max(0, Math.min(tabs.length - 1, Math.round(to)))];
		if (!a.enabled()) {
			return;
		}
		float my = tabY(from) + (tabY(to) - tabY(from)) * e;
		DsPaint.surface(c, a.x(), my, a.width(), a.height(), Ds.rControl(), DsTheme.SELECTED, 0);
	}

	/** One tab. */
	private final class Tab extends Pressable {
		private final int index;
		private final TextLine full;
		private final TextLine small;
		@Nullable DsIcon icon;
		@Nullable TextLine count;
		@Nullable TextLine caption;
		int dot;
		/** The count badge: -1 no slot, 0 an empty slot, more a number ({@link #badge}). */
		int badge = -1;
		@Nullable TextLine badgeText;

		Tab(int index, String label) {
			super(null);
			this.index = index;
			this.full = new TextLine(DsType.LABEL, label);
			this.small = new TextLine(TOPBAR_SMALL, label);
		}

		private TextLine label() {
			return style == Style.TOPBAR && topSmall ? small : full;
		}

		/** The label, icon, count and dot, in units, with a unit spare: the pixel rounding of a half-step scale never cuts a word. */
		float contentWidth(boolean smallFace) {
			com.flintclient.client.render.Canvas c = measure();
			float text = c.width(smallFace ? small : full) / c.unitScale();
			float iconW = icon != null ? Ds.ICON_20 + Ds.S8 : 0;
			float countW = count != null ? c.width(count) / c.unitScale() + Ds.S8 : 0;
			float dotW = dot != 0 ? DOT + Ds.S8 : 0;
			float badgeW = badge >= 0 ? BADGE_SLOT + Ds.S4 : 0;
			return (float) Math.ceil(text + iconW + countW + dotW + badgeW + (style == Style.TOPBAR ? 1 : 0));
		}

		@Override
		public float prefWidth() {
			float pad = style == Style.UNDERLINE ? 0 : style == Style.TOPBAR ? topPad : Ds.S16;
			return contentWidth(style == Style.TOPBAR && topSmall) + 2 * pad;
		}

		@Override
		public String narration() {
			return withReason(full.text() + ", tab " + (index + 1) + " of " + tabs.length + (index == selected ? ", selected" : ""));
		}

		@Override
		public void activate() {
			if (enabled()) {
				choose(index);
			}
		}

		@Override
		protected void paint(Canvas c) {
			boolean on = index == selected;
			float lit = enabled() ? hover : 0;
			float r = style == Style.PILL ? Ds.PILL : Ds.rControl();
			if (style == Style.PILL) {
				if (on) {
					DsPaint.surface(c, x, y, w, h, r, DsTheme.SURFACE_4, DsTheme.LINE_STRONG);
				} else if (lit > 0.01F) {
					DsPaint.surface(c, x, y, w, h, r, DsTheme.alpha(DsTheme.HOVER, lit), 0);
				}
			} else if (style == Style.NAV) {
				// The selected fill is the list's (DsTabs.paint), gliding with the accent mark.
				if (!on && lit > 0.01F) {
					DsPaint.surface(c, x, y, w, h, r, DsTheme.alpha(DsTheme.HOVER, lit), 0);
				}
			}
			// The label cross-fades to full ink as the mark arrives (and away as it leaves), never a snap.
			float sel = style == Style.TOPBAR || style == Style.UNDERLINE ? markAt(index) : on ? 1 : 0;
			int rest = DsTheme.mix(DsTheme.TEXT_3, style == Style.TOPBAR ? DsTheme.TEXT : DsTheme.TEXT_2, lit);
			int ink = !enabled() ? DsTheme.TEXT_4 : sel >= 1 ? DsTheme.TEXT : DsTheme.mix(rest, DsTheme.TEXT, sel);
			float pad = style == Style.UNDERLINE ? 0 : style == Style.NAV ? Ds.S16 : style == Style.TOPBAR ? topPad : Ds.S16 - squeeze;
			TextLine label = label();
			float left = x + pad;
			float mid = y + h / 2;
			if (icon != null) {
				DsIcons.drawCentered(c, icon, left + Ds.ICON_20 / 2, mid, Ds.ICON_20, ink);
				left += Ds.ICON_20 + Ds.S8;
			}
			// With a caption the label and caption sit as one block in the middle; else the label is centred.
			float lhLabel = DsType.lineHeight(DsType.LABEL);
			float lhCaption = DsType.lineHeight(DsType.CAPTION);
			boolean twoLines = caption != null && style == Style.NAV;
			float cy = twoLines ? mid - (lhLabel + lhCaption) / 2 + lhLabel / 2 : mid;
			float maxW = x + w - pad - left - (count != null ? DsPaint.width(c, count) + Ds.S8 : 0) - (dot != 0 ? DOT + Ds.S8 : 0)
				- (badge >= 0 ? BADGE_SLOT + Ds.S4 : 0);
			// A top bar's label is drawn whole (its bar made room for it); others end in "…" when squeezed.
			boolean whole = style == Style.TOPBAR;
			DsPaint.text(c, label, left, cy, whole ? 0 : maxW, ink);
			if (twoLines) {
				DsPaint.text(c, caption, left, cy + lhLabel / 2 + lhCaption / 2, x + w - pad - left, !enabled() ? DsTheme.TEXT_4 : DsTheme.TEXT_3);
			}
			if (dot != 0) {
				float dx = left + (whole ? DsPaint.width(c, label) : Math.min(maxW, DsPaint.width(c, label))) + Ds.S8;
				int d = Math.max(2, c.px(DOT));
				int px = c.px(dx);
				int py = c.px(cy) - d / 2;
				c.roundRect(px, py, d, d, d / 2, dot);
			}
			if (count != null) {
				DsPaint.textRight(c, count, x + w - pad, cy, 0, DsTheme.TEXT_4);
			}
			TextLine number = badgeText;
			if (badge > 0 && number != null) {
				float bx = left + Math.min(maxW, DsPaint.width(c, label)) + Ds.S4;
				float bw = Math.min(BADGE_SLOT, Math.max(BADGE_H, DsPaint.width(c, number) + Ds.S4));
				DsChipFace.ACCENT.paint(c, bx, cy - BADGE_H / 2, bw, BADGE_H, 0);
				DsPaint.textCentered(c, number, bx + bw / 2, cy, 0, DsChipFace.ACCENT.ink(0));
			}
			DsPaint.focusRing(c, x, y, w, h, r, focus);
		}
	}
}

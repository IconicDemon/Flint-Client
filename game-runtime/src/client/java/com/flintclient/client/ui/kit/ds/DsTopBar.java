package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import org.jspecify.annotations.Nullable;

/**
 * The one labelled top bar every full-screen Flint activity sits under (direction A): 92 px high at 1080p with 32 px side
 * padding, Flint's real mark (and the "Flint" wordmark where there is room for it) on the left, the page tabs centred, text only,
 * the active one over a 2 px accent line at the bottom edge, and on the right whatever the screen adds (the account chip) then
 * one close button ("Close (Esc)"). Its surface is the first surface at 94% with a hairline under it.
 *
 * <p>Owner-eye audit 12-20: the mark shows at every width (only the wordmark gives way, when it would push the tabs off centre);
 * the tabs are text-only at every width (one nav design); one close control, no "Esc" key cap beside it. Every tab label shows
 * whole at every width ({@link #plan}: the gaps shrink, then the 13 px face, then the wordmark goes). On a {@link DsScreen}
 * it opens as A says: it fades in with the screen and drops 8 px over {@link DsMotion#OPEN_BAR} while the content rises (it never
 * moves with the content).
 */
public class DsTopBar extends Node {
	/** The bar's height in units (92 px at 1080p: grown with the kit's type ramp). */
	public static final float HEIGHT = 46;
	/** The side padding in units (32 px at 1080p). */
	public static final float SIDE = 16;
	/** The mark's height in units (24 px at 1080p, 30 px at 1440p; never under {@link #MIN_MARK_PX}). */
	private static final float MARK = 12;
	/** The least the mark is drawn at, in pixels: all three facets read (review 12-21: a smudge at 854 x 480). */
	private static final int MIN_MARK_PX = 18;
	/** The close button's hit area in units (32 px at 1080p). */
	private static final float CLOSE = 16;
	/** The least padding each side of a tab's label, in units: a 12 px gap between labels at 1080p. */
	static final float MIN_PAD = 3;

	private final DsTabs tabs;
	/** The wordmark beside the mark: the logo the player picked ({@code render.FlintLogo}), New "Flint" or Old "FLINT". */
	private final TextLine wordmarkNew = new TextLine(DsType.TITLE, "Flint");
	private final TextLine wordmarkOld = new TextLine(com.flintclient.client.render.ScaledFont.exact(com.flintclient.client.render.FlintFonts.UI_BLACK, 11.5F), "FLINT");

	private TextLine wordmark() {
		return com.flintclient.client.render.FlintLogo.old() ? wordmarkOld : wordmarkNew;
	}
	private final Node right = new Node();
	private @Nullable DsIconButton close;
	private boolean showMark = true;
	/** Whether the wordmark fits beside the mark this layout (it never pushes the tabs off centre). */
	private boolean wordmarkFits = true;

	/**
	 * Tabs {@code labels}, {@code selected} first; {@code listener} hears tab changes. {@code icons} are no longer drawn (text-only
	 * tabs at every width); the parameter stays for the screens that pass them.
	 */
	public DsTopBar(String[] labels, DsIcon @Nullable [] icons, int selected, DsTabs.@Nullable Listener listener) {
		this.tabs = add(new DsTabs(labels, selected, listener).style(DsTabs.Style.TOPBAR).icons(null));
		add(right);
		this.h = HEIGHT;
	}

	/**
	 * The width the mark, tabs, account and close button spread over ({@link #frameWidth}): the whole bar on a 16:9 or narrower
	 * window; on an ultrawide one a 16:9 frame of the window's height in the middle (the bar's band still runs edge to edge).
	 */
	private float innerW;

	/**
	 * The bar's frame on a {@code width}-unit bar of a {@code height}-unit screen: at most a 16:9 frame of the height, so on a
	 * 21:9 or 32:9 window the mark and close button sit where a 16:9 window has them around the same centred page (fit review
	 * 12-22: at 5120 x 1440 they were at the far screen edges, the page a narrow column between them). Never under the page
	 * container's span. Pure.
	 */
	static float frameWidth(float width, float height) {
		if (height <= 0) {
			return width;
		}
		return Math.min(width, Math.max(FRAME_LEAST, height * 16.0F / 9.0F));
	}

	/** The least frame width in units: the widest page container (800) and its 32-unit gutters. */
	static final float FRAME_LEAST = 864;

	/** The frame's left edge: centred in the bar. */
	private float innerX() {
		float iw = innerW > 0 ? Math.min(innerW, w) : w;
		return x + (w - iw) / 2;
	}

	/** The tab row (select a tab, add a status dot). */
	public DsTabs tabs() {
		return tabs;
	}

	/** Hides the Flint mark and wordmark (a screen whose own header names it). */
	public DsTopBar wordmark(boolean on) {
		showMark = on;
		return this;
	}

	/** Adds {@code node} to the right group (left to right in the order added), before the close button. */
	public <T extends Node> T addRight(T node) {
		right.add(node);
		invalidate();
		return node;
	}

	/** Shows the close button at the far right ("Close (Esc)"); {@code action} closes the screen. */
	public DsTopBar onClose(Runnable action) {
		if (close == null) {
			close = add(new DsIconButton(DsIcon.X, "Close (Esc)", action));
		}
		invalidate();
		return this;
	}

	@Override
	public float prefHeight(float width) {
		return HEIGHT;
	}

	@Override
	protected void layout() {
		float cy = y + h / 2;
		innerW = frameWidth(w, screen() != null ? screen().uiHeight() : 0);
		float ix = innerX(), iw = innerW;
		float rightEdge = ix + iw - SIDE;
		if (close != null) {
			float s = Math.max(CLOSE, close.prefWidth());
			close.setBounds(rightEdge - s, cy - s / 2, s, s);
			rightEdge -= s + Ds.S16;
		}
		// The right group, right-aligned, its children side by side 8 px apart.
		float groupW = 0;
		for (int i = 0; i < right.childCount(); i++) {
			Node n = right.child(i);
			if (n.visible()) {
				groupW += n.prefWidth() + (groupW > 0 ? Ds.S8 : 0);
			}
		}
		right.setBounds(rightEdge - groupW, y, groupW, h);
		float cx = rightEdge - groupW;
		for (int i = 0; i < right.childCount(); i++) {
			Node n = right.child(i);
			if (!n.visible()) {
				continue;
			}
			float nw = n.prefWidth();
			float nh = n.prefHeight(nw);
			n.setBounds(cx, cy - nh / 2, nw, nh);
			cx += nw + Ds.S8;
		}
		// The tabs, centred in the bar, kept clear of the mark and the right group, every label whole ({@link #plan}). The wordmark
		// shows only where the plan keeps it and the centred tabs leave room for it.
		float limitRight = rightEdge - groupW - Ds.S32;
		float markSpace = showMark ? markUnits() + Ds.S32 : 0;
		float wordmarkSpace = showMark ? wordmarkWidth() + Ds.S32 : 0;
		Plan fit = plan(limitRight - (ix + SIDE), wordmarkSpace, markSpace, tabs.contentWidths(false), tabs.contentWidths(true));
		tabs.fitTopBar(fit.pad(), fit.small());
		float markEdge = ix + SIDE + markSpace;
		float tw = Math.min(tabs.prefWidth(), Math.max(0, limitRight - markEdge));
		float centred = ix + (iw - tw) / 2;
		wordmarkFits = showMark && fit.wordmark() && ix + SIDE + wordmarkSpace <= Math.min(centred, limitRight - tw);
		float tx = Math.max(markEdge, Math.min(centred, limitRight - tw));
		tabs.setBounds(tx, y, tw, h);
	}

	/** How the tabs fit: the padding each side of a label (units), whether in the small face, whether the wordmark's text shows. */
	record Plan(float pad, boolean small, boolean wordmark) {
	}

	/**
	 * The fit for {@code room} units between the bar's side padding and the right group: the full padding (16 px) when it fits,
	 * else the padding shrinks to what fits down to {@link #MIN_PAD}; then the labels take the 13 px face; last, the wordmark's
	 * text goes (the mark stays). A tab is never cut short: past all that the padding gives way. {@code wordmarkSpace} and
	 * {@code markSpace}: what the left end takes with and without the text; {@code full} and {@code small}: the tabs' widths
	 * without padding in each face. Pure.
	 */
	static Plan plan(float room, float wordmarkSpace, float markSpace, float[] full, float[] small) {
		int n = Math.max(1, full.length);
		float fullW = sum(full);
		float smallW = sum(small);
		float pad = (room - wordmarkSpace - fullW) / (2 * n);
		if (pad >= MIN_PAD) {
			return new Plan(Math.min(Ds.S16, pad), false, true);
		}
		pad = (room - wordmarkSpace - smallW) / (2 * n);
		if (pad >= MIN_PAD) {
			return new Plan(Math.min(Ds.S16, pad), true, true);
		}
		pad = (room - markSpace - smallW) / (2 * n);
		return new Plan(Math.max(0, Math.min(Ds.S16, pad)), true, false);
	}

	private static float sum(float[] values) {
		float total = 0;
		for (float v : values) {
			total += v;
		}
		return total;
	}

	/** The mark's height in units at this frame's scale: {@link #MARK}, or {@link #MIN_MARK_PX} where that is more. */
	private float markUnits() {
		float scale = measure().unitScale();
		return Math.max(MARK, scale > 0 ? MIN_MARK_PX / scale : MARK);
	}

	private float wordmarkWidth() {
		Canvas c = measure();
		return markUnits() + Ds.S8 + c.width(wordmark()) / c.unitScale();
	}

	@Override
	protected void paint(Canvas c) {
		KitScreen s = screen();
		float shift = 0;
		if (s instanceof DsScreen ds) {
			shift = -s.contentShift() - DsMotion.rise(ds.barIn());
		}
		// A tab switch between Flint's menus (KitScreen.handoff): the content fades and slides in, the bar stays where it was.
		float sw = s != null ? s.frameSwitchIn() : 1;
		barOpacity = c.opacity();
		barReveal = c.reveal();
		if (s != null && sw < 1) {
			c.setOpacity(sw > 0.001F ? barOpacity / sw : s.opacity());
			// The bar's own pictures (the avatar) stay as they were too.
			c.setReveal(s.opacity());
			c.pushOffset(-c.px(s.frameSwitchX()), c.px(shift) - c.px(s.frameSwitchY()));
		} else {
			c.pushOffset(0, c.px(shift));
		}
		DsPaint.surface(c, x, y, w, h, 0, DsTheme.alpha(DsTheme.SURFACE_1, 0.94F), 0);
		DsPaint.divider(c, x, y + h - 0.5F, w, DsTheme.LINE);
		if (showMark) {
			// The real three-facet mark, never an outline.
			float cy = y + h / 2;
			// The brand vector rasterised at exactly its device size and drawn 1:1 (lead 12-20); the theme's core (ink on light).
			float mu = markUnits();
			int mh = Math.max(MIN_MARK_PX, c.px(innerX() + SIDE + mu) - c.px(innerX() + SIDE));
			int mw = com.flintclient.client.render.MaskAtlas.markWidth(mh);
			c.mark(c.px(innerX() + SIDE + mu / 2) - mw / 2, c.px(cy) - mh / 2, mh, 1.0F, false);
			if (wordmarkFits) {
				DsPaint.text(c, wordmark(), innerX() + SIDE + mu + Ds.S8, cy, 200, DsTheme.TEXT);
			}
		}
	}

	@Override
	protected void paintOver(Canvas c) {
		c.popOffset();
		c.setOpacity(barOpacity);
		c.setReveal(barReveal);
	}

	/** The canvas opacity and reveal before {@link #paint} lifted them for a tab switch (put back after the bar's children). */
	private float barOpacity = 1;
	private float barReveal = 1;
}

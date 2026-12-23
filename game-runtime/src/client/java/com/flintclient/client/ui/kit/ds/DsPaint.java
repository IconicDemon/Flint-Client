package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Kit;

/**
 * The kit's drawing helpers, in UI units snapped to whole pixels: surfaces, the keyboard focus ring, elevation (soft rings, no
 * blur pass, no texture), and text placed by its vertical centre and cut short only when it doesn't fit. Platform-free.
 */
public final class DsPaint {
	private DsPaint() {
	}

	/** A rounded surface with an optional 1 px border ({@code border} 0 for none). */
	public static void surface(Canvas c, float x, float y, float w, float h, float radius, int fill, int border) {
		int x0 = c.px(x);
		int y0 = c.px(y);
		int pw = c.px(x + w) - x0;
		int ph = c.px(y + h) - y0;
		int r = Math.min(c.px(radius), Math.min(pw, ph) / 2);
		if ((fill >>> 24) != 0) {
			c.roundRect(x0, y0, pw, ph, r, fill);
		}
		if ((border >>> 24) != 0) {
			c.ring(x0, y0, pw, ph, r, hairline(c), border);
		}
	}

	/**
	 * {@link #surface} from corner pieces and fills only ({@link Canvas#roundRectCorners}, {@link Canvas#ringCorners}): for a
	 * surface that changes size every frame (a sliding segment), which then needs no new picture per size.
	 */
	public static void surfaceCorners(Canvas c, float x, float y, float w, float h, float radius, int fill, int border) {
		int x0 = c.px(x);
		int y0 = c.px(y);
		int pw = c.px(x + w) - x0;
		int ph = c.px(y + h) - y0;
		int r = Math.min(c.px(radius), Math.min(pw, ph) / 2);
		if ((fill >>> 24) != 0) {
			c.roundRectCorners(x0, y0, pw, ph, r, fill);
		}
		if ((border >>> 24) != 0) {
			c.ringCorners(x0, y0, pw, ph, r, hairline(c), border);
		}
	}

	/** One pixel, two at 4 or more pixels per unit: thin borders that stay visible at high GUI scales. */
	public static int hairline(Canvas c) {
		return c.unitScale() >= 4 ? 2 : 1;
	}

	/**
	 * The keyboard focus ring: a neutral ring {@link Ds#FOCUS_GAP} outside the control, {@link Ds#FOCUS_WIDTH} wide (direction A:
	 * never the accent, never red), faded in by {@code amount} (nodes ease it only for keyboard focus, never for the pointer).
	 */
	public static void focusRing(Canvas c, float x, float y, float w, float h, float radius, float amount) {
		focusRing(c, x, y, w, h, radius, amount, DsTheme.focusRing());
	}

	/** {@link #focusRing} in {@code argb} (a primary button's ring is the accent line, direction A). */
	public static void focusRing(Canvas c, float x, float y, float w, float h, float radius, float amount, int argb) {
		if (amount <= 0.01F) {
			return;
		}
		float g = Ds.FOCUS_GAP + Ds.FOCUS_WIDTH;
		int x0 = c.px(x - g);
		int y0 = c.px(y - g);
		int x1 = c.px(x + w + g);
		int y1 = c.px(y + h + g);
		int width = Math.max(1, c.px(Ds.FOCUS_WIDTH));
		if (Kit.prefs().highContrast()) {
			width++;
		}
		int r = Math.min(c.px(radius + g), Math.min(x1 - x0, y1 - y0) / 2);
		c.ring(x0, y0, x1 - x0, y1 - y0, r, width, DsTheme.alpha(argb, amount));
	}

	/**
	 * A soft shadow under a surface: level 1 (a card over the game), 2 (menus, popovers, toasts) or 3 (dialogs, sheets). Drawn
	 * as a few rings of falling alpha, a little lower than the surface: no blur pass and nothing uploaded.
	 */
	public static void elevation(Canvas c, float x, float y, float w, float h, float radius, int level) {
		// Glass is flat: no shadow under a see-through panel (it would show through it).
		if (level <= 0 || DsTheme.glassDrawing()) {
			return;
		}
		int steps = level == 1 ? 3 : level == 2 ? 5 : 8;
		float strength = DsTheme.light() ? (level == 3 ? 0.10F : 0.07F) : (level == 3 ? 0.20F : 0.14F);
		int ink = DsTheme.light() ? 0xFF3A2A20 : 0xFF000000;
		int x0 = c.px(x);
		int y0 = c.px(y + (level == 1 ? 0.5F : level == 2 ? 1 : 2));
		int pw = c.px(x + w) - c.px(x);
		int ph = c.px(y + h) - c.px(y);
		int r = Math.min(c.px(radius), Math.min(pw, ph) / 2);
		for (int i = steps; i >= 1; i--) {
			float a = strength * (1.0F - (i - 1) / (float) steps) / steps * 2.2F;
			c.ring(x0 - i, y0 - i, pw + 2 * i, ph + 2 * i, r + i, 1, DsTheme.alpha(ink, a));
		}
	}

	/** Draws {@code line} from {@code x}, its capitals centred on {@code cy}, cut short with "…" past {@code maxW} (0: no limit). */
	public static void text(Canvas c, TextLine line, float x, float cy, float maxW, int argb) {
		int base = c.baselineFor(line, c.px(cy));
		if (maxW > 0) {
			c.text(line, c.px(x), base, argb, c.px(x + maxW) - c.px(x));
		} else {
			c.text(line, c.px(x), base, argb);
		}
	}

	/** {@link #text} ending at {@code right}. */
	public static void textRight(Canvas c, TextLine line, float right, float cy, float maxW, int argb) {
		int base = c.baselineFor(line, c.px(cy));
		if (maxW > 0) {
			c.textRight(line, c.px(right), base, argb, c.px(maxW));
		} else {
			c.textRight(line, c.px(right), base, argb);
		}
	}

	/** {@link #text} centred on {@code cx}. */
	public static void textCentered(Canvas c, TextLine line, float cx, float cy, float maxW, int argb) {
		int base = c.baselineFor(line, c.px(cy));
		if (maxW > 0) {
			c.textCentered(line, c.px(cx), base, argb, c.px(maxW));
		} else {
			c.textCentered(line, c.px(cx), base, argb);
		}
	}

	/** The width of {@code line} in units at the canvas' scale. */
	public static float width(Canvas c, TextLine line) {
		return c.width(line) / c.unitScale();
	}

	/** True when {@code line} is wider than {@code maxW} units (it would be cut short). */
	public static boolean overflows(Canvas c, TextLine line, float maxW) {
		return c.width(line) > c.px(maxW);
	}

	/** A 1 px divider from ({@code x}, {@code y}) {@code w} units long. */
	public static void divider(Canvas c, float x, float y, float w, int argb) {
		int y0 = c.px(y);
		c.fill(c.px(x), y0, c.px(x + w), y0 + hairline(c), argb);
	}
}

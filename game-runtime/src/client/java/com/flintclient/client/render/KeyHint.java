package com.flintclient.client.render;

import java.util.Locale;

/**
 * The menu hint's look, the same on every line (26.x, 1.21.x, 1.19.x, 1.8.9): one small capsule at the top right, the player's
 * menu key on a keycap in the theme's accent ("RShift") and "Flint menu" beside it, in Minecraft's font with no shadow. The
 * capsule follows the theme (dark and see-through, cream on a light theme). It eases in, stays about three and a half seconds
 * and fades out. Sizes are in Minecraft font pixels, drawn at {@link #unit} screen pixels each: about half the GUI scale, so it
 * stays small at every GUI scale and window size. Platform-free.
 */
public final class KeyHint {
	/** How long it shows. */
	public static final long SHOW_MILLIS = 3500;
	/** The capsule's height, the keycap's, the space around the keycap, and the keycap's text padding (font pixels). */
	static final int HEIGHT = 15;
	static final int KEY_HEIGHT = 11;
	static final int INSET = 2;
	static final int KEY_PAD = 3;
	/** Between the keycap and the label, and after the label. */
	static final int GAP = 4;
	static final int END = 6;
	/** The keycap's corner radius; the capsule's is this plus {@link #INSET}, so the two curves run side by side. */
	static final int KEY_RADIUS = 2;
	/** The longest key name a keycap shows (a longer one is cut short). */
	static final int MAX_KEY = 12;

	private KeyHint() {
	}

	/**
	 * Screen pixels per font pixel at GUI scale {@code guiScale}: half of it, rounded up (1, 1, 2, 2, 3, 3...), never over it.
	 * At 1080p's usual GUI scale 4 the capsule is 30 pixels tall.
	 */
	public static int unit(int guiScale) {
		return Math.max(1, (Math.max(1, guiScale) + 1) / 2);
	}

	/** The capsule's height in pixels at {@code unit}. */
	public static int height(int unit) {
		return HEIGHT * unit;
	}

	/** The capsule's full width in pixels: keycap, gap and label ({@code keyPx} and {@code labelPx}: the texts' widths). */
	public static int width(int keyPx, int labelPx, int unit) {
		return keyWidth(keyPx, unit) + (INSET + GAP + END) * unit + labelPx;
	}

	/** The capsule's width with the keycap alone (when the label doesn't fit). */
	public static int keyOnlyWidth(int keyPx, int unit) {
		return keyWidth(keyPx, unit) + 2 * INSET * unit;
	}

	static int keyWidth(int keyPx, int unit) {
		return keyPx + 2 * KEY_PAD * unit;
	}

	/**
	 * Draws the capsule with its right edge at {@code right} and its top at {@code y}, at most {@code maxW} wide (the label is
	 * left out when it doesn't fit), {@code alpha} opaque (0 to 1). Minecraft's font must be on ({@link PixelFace#begin} at
	 * {@code unit}). Returns the width drawn.
	 */
	public static int paint(Canvas c, TextLine key, TextLine label, int right, int y, int unit, int maxW, float alpha) {
		int keyPx = c.width(key);
		int labelPx = c.width(label);
		int full = width(keyPx, labelPx, unit);
		boolean withLabel = full <= maxW;
		int w = withLabel ? full : Math.min(maxW, keyOnlyWidth(keyPx, unit));
		if (w <= 0) {
			return 0;
		}
		int h = height(unit);
		int x = right - w;
		c.roundRect(x, y, w, h, (KEY_RADIUS + INSET) * unit, NoticeStyle.fade(NoticeStyle.FILL, alpha));
		// The keycap: the accent with a darker lip along its bottom, like a key seen from the front.
		int kx = x + INSET * unit;
		int ky = y + (h - KEY_HEIGHT * unit) / 2;
		int kw = Math.min(keyWidth(keyPx, unit), w - 2 * INSET * unit);
		int kh = KEY_HEIGHT * unit;
		int r = KEY_RADIUS * unit;
		c.roundRect(kx, ky, kw, kh, r, NoticeStyle.fade(Palette.ACCENT_PRESS, alpha));
		c.roundRect(kx, ky, kw, kh - unit, r, NoticeStyle.fade(Palette.ACCENT, alpha));
		int keyCentre = ky + (kh - unit) / 2;
		c.text(key, kx + KEY_PAD * unit, c.baselineFor(key, keyCentre), NoticeStyle.fade(Palette.ACCENT_INK, alpha), kw - 2 * KEY_PAD * unit);
		if (withLabel) {
			c.text(label, kx + kw + GAP * unit, c.baselineFor(label, y + h / 2), NoticeStyle.fade(NoticeStyle.TEXT, alpha));
		}
		return w;
	}

	/**
	 * A key's name as a keycap shows it: short and readable ("Right Shift" → "RShift", "Left Control" → "LCtrl", "Page Up" →
	 * "PgUp", "Keypad 5" → "Num 5"), a single letter in capitals, at most {@link #MAX_KEY} characters.
	 */
	public static String shortName(String name) {
		String n = name == null ? "" : name.replace('_', ' ').strip();
		if (n.isEmpty()) {
			return "?";
		}
		String lower = n.toLowerCase(Locale.ROOT);
		String side = "";
		if (lower.startsWith("right ")) {
			side = "R";
			n = n.substring(6).strip();
		} else if (lower.startsWith("left ")) {
			side = "L";
			n = n.substring(5).strip();
		}
		String word = n.toLowerCase(Locale.ROOT);
		String body = switch (word) {
			case "shift" -> "Shift";
			case "control", "ctrl" -> "Ctrl";
			case "alt" -> "Alt";
			case "win", "super", "windows", "meta", "cmd", "command" -> "Win";
			case "page up" -> "PgUp";
			case "page down" -> "PgDn";
			case "insert" -> "Ins";
			case "delete" -> "Del";
			case "backspace" -> "Bksp";
			case "caps lock" -> "Caps";
			case "scroll lock" -> "ScrLk";
			case "num lock" -> "NumLk";
			case "print screen" -> "PrtSc";
			case "escape" -> "Esc";
			default -> word.startsWith("keypad ") ? "Num " + n.substring(7).strip() : n;
		};
		String shown = side + body;
		if (shown.length() == 1) {
			shown = shown.toUpperCase(Locale.ROOT);
		}
		return shown.length() > MAX_KEY ? shown.substring(0, MAX_KEY - 1) + "…" : shown;
	}
}

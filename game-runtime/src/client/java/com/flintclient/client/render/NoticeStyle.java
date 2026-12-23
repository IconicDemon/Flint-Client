package com.flintclient.client.render;

/**
 * The tokens and timing every Flint toast shares ({@link NoticeCard} draws them all, one size, one look): the space kept free at the
 * screen's edge and above each toast, the fade, and the colours that follow the theme. Platform-free: the toasts (26.x to 1.19.x)
 * and 1.8.9's notices use it.
 */
public final class NoticeStyle {
	/** The space kept free at the screen's right edge, in GUI units: 24 px at GUI scale 2, the same as the gap between toasts. */
	public static final float MARGIN = 12;
	/**
	 * The space above a toast in its two 32-unit slots (26.x to 1.19.x; 1.8.9 keeps the same steps): Minecraft stacks toasts from the
	 * screen's very top, so this is both the first toast's distance from the top and the gap between two toasts, the same as
	 * {@link #MARGIN}. A {@link NoticeCard} ({@link NoticeCard#HEIGHT} 52) and this fill two slots exactly.
	 */
	public static final float TOP = 12;
	/** How long a notice eases in and fades out. */
	public static final long FADE_IN_MILLIS = 220;
	public static final long FADE_OUT_MILLIS = 420;
	/** Text and secondary text: white and grey on the dark pill; cocoa and its muted tone on a light theme's cream one. */
	public static int TEXT = 0xFFFFFFFF;
	public static int SECONDARY = 0xFFB4B4B4;
	/** The accent mark and key chips: the theme's accent tint (follows {@link Palette}). */
	public static int ACCENT = Palette.ACCENT_TEXT;
	/** The pill: near-black, about half see-through (cream at 92% on a light theme). */
	public static int FILL = 0x9E0C0C0E;
	/**
	 * Flint Friends' card ({@link NoticeCard}): near-black at 94% with a faint light hairline and a soft shadow (cream with a
	 * faint dark one on a light theme); {@code CARD_SOLID} is its colour fully opaque (the ring around the kind's dot).
	 */
	public static int CARD_FILL = 0xF0131316;
	public static int CARD_EDGE = 0x22FFFFFF;
	public static int CARD_SHADOW = 0x50000000;
	public static int CARD_SOLID = 0xFF131316;

	static {
		Palette.follow(NoticeStyle::followTheme);
		// The theme may already be set (the launch theme is applied before the first notice loads this class).
		followTheme();
	}

	private NoticeStyle() {
	}

	private static void followTheme() {
		ACCENT = Palette.ACCENT_TEXT;
		boolean light = Palette.light();
		TEXT = light ? 0xFF2A211C : 0xFFFFFFFF;
		SECONDARY = light ? 0xFF6E5E52 : 0xFFB4B4B4;
		FILL = light ? 0xEBE3DBCF : 0x9E0C0C0E;
		CARD_FILL = light ? 0xF7FBF6F0 : 0xF0131316;
		CARD_EDGE = light ? 0x332A211C : 0x22FFFFFF;
		CARD_SHADOW = light ? 0x26000000 : 0x50000000;
		CARD_SOLID = light ? 0xFFFBF6F0 : 0xFF131316;
	}

	/**
	 * The width a notice takes: what its content wants ({@code wantedPx}), never more than the screen ({@code screenPx}) less
	 * {@code marginPx} at each side, never below zero.
	 */
	public static int fitWidth(int wantedPx, int screenPx, int marginPx) {
		return Math.max(0, Math.min(wantedPx, screenPx - 2 * marginPx));
	}

	/**
	 * How opaque a notice is {@code visibleMillis} after it appeared, shown for {@code showMillis}: easing in, then a gentle fade
	 * at its end (0 to 1).
	 */
	public static float alpha(long visibleMillis, long showMillis) {
		float in = visibleMillis >= FADE_IN_MILLIS ? 1.0F : easeOut(Math.max(0, visibleMillis) / (float) FADE_IN_MILLIS);
		long left = showMillis - visibleMillis;
		float out = left >= FADE_OUT_MILLIS ? 1.0F : Math.max(0.0F, left / (float) FADE_OUT_MILLIS);
		return Math.min(in, out * out * (3 - 2 * out));
	}

	/** {@code argb} with its alpha multiplied by {@code alpha} (0 to 1). */
	public static int fade(int argb, float alpha) {
		int a = Math.round((argb >>> 24) * Math.max(0.0F, Math.min(1.0F, alpha)));
		return a << 24 | argb & 0xFFFFFF;
	}

	private static float easeOut(float t) {
		float u = 1 - t;
		return 1 - u * u * u;
	}
}

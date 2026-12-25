package com.flintclient.client.render;

import com.flintclient.client.control.LookChoice;

/**
 * Flint's logo in game, one place for every screen (1.9.1 "New vs Old", {@link LookChoice.Part#LOGO}): the three-facet mark and
 * the wordmark beside it. The New logo is the 1.0.9 lockup ("Flint" heavy, a dimmer "Client", the launcher's wordmark, -0.01 em);
 * the Old logo is the 1.0.8 one ("FLINT" black capitals, "CLIENT" in capitals, the mark larger beside them; the title's "FLINT"
 * in Outfit Bold, +0.34 em). The mark's shape is the brand vector in both (it never changed); its colours follow the theme in
 * both, with the 1.0.9 fix kept: an ink core on a light theme, where the brand's cream core would vanish.
 *
 * <p>Screens ask here instead of writing "Flint" / "FLINT CLIENT" themselves, so an Old screen (the old title, the old Right
 * Shift menu, the old pause menu) gets the logo the player picked without knowing about the switch. Platform-free (1.8.9 too).
 * Read once per launch, as every part of the switch.
 */
public final class FlintLogo {
	/** The title's 1.0.8 wordmark tracking ({@link FlintFonts#WORDMARK}, the "FLINT" beside the mark). */
	public static final float OLD_TITLE_TRACKING = 0.34F;
	/** The 1.0.9 wordmark tracking (the launcher's {@code .wordmark}). */
	public static final float NEW_TRACKING = -0.01F;

	private FlintLogo() {
	}

	/** True when the player picked the Old (1.0.8) Flint logo. */
	public static boolean old() {
		return LookChoice.isOld(LookChoice.Part.LOGO);
	}

	/** The wordmark's first word: "FLINT" (Old) or "Flint" (New). */
	public static String word() {
		return word(old());
	}

	/** The wordmark's second word: "CLIENT" (Old) or "Client" (New). */
	public static String second() {
		return second(old());
	}

	/** The whole lockup's words: "FLINT CLIENT" (Old) or "Flint Client" (New). */
	public static String lockup() {
		return word() + " " + second();
	}

	/** The wordmark's tracking in em (the watermark's and the kit's bar's): 0 in the Old capitals, -0.01 in the New. */
	public static float tracking() {
		return old() ? 0.0F : NEW_TRACKING;
	}

	/** The face of the wordmark's first word at Flint's UI sizes: Black (Old) or Heavy (New). */
	public static FlintFonts heavyFace() {
		return old() ? FlintFonts.UI_BLACK : FlintFonts.UI_HEAVY;
	}

	/** Pure: the first word for a look. */
	static String word(boolean old) {
		return old ? "FLINT" : "Flint";
	}

	/** Pure: the second word for a look. */
	static String second(boolean old) {
		return old ? "CLIENT" : "Client";
	}

	/** The mark's width in pixels for a mark {@code heightPx} tall (the same shape in both looks). */
	public static int markWidth(int heightPx) {
		return MaskAtlas.markWidth(heightPx);
	}

	/** Draws the mark, {@code heightPx} tall, top left at ({@code x}, {@code y}) pixels, in the theme's colours. */
	public static void mark(Canvas c, int x, int y, int heightPx, float alpha) {
		c.mark(x, y, heightPx, alpha);
	}
}

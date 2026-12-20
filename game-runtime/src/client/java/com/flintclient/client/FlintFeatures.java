package com.flintclient.client;

/**
 * Flint features a release ships with or without, decided when it is built. Each is a compile-time constant, so a feature
 * that is off costs nothing at run time: its code stays in the source (and in the jar) but is never reached, its mixins are
 * not applied ({@link FlintMixinPlugin}; 1.8.9: {@code FlintLegacyMixinPlugin}), and it shows nowhere. The launcher has the
 * matching switch ({@code app/src-tauri/src/recap_natives.rs} {@code ENABLED}). Platform-free (every line, 1.8.9 included).
 */
public final class FlintFeatures {
	/**
	 * Recap, the instant replay ({@code flint_clips}): the live buffer and the Save clip key (F8), the clip library and its
	 * Right Shift button, the player, POV/Inspect and export. Off in 1.0.5 (owner, 11-26); 1.0.6 turns it back on here and in
	 * the launcher. While off, a saved layout's Recap settings are kept as they are in the file (not read, not removed).
	 */
	public static final boolean RECAP = false;

	/**
	 * Fight Review (the card after a fight) and Fight Progress (your last 10 fights against the 10 before), 1.0.8's fight tools.
	 * Hidden in 1.0.8 until the owner asks for them (owner, 12-17): no card, no page, no search result, and no fight is kept.
	 * Lag Source stays. While off, a saved layout's settings for them are kept as they are in the file (not read, not removed).
	 */
	public static final boolean FIGHT_TOOLS = false;

	private FlintFeatures() {
	}

	/** Whether a Flint mixin class belongs to Recap (its capture hooks, POV recorder and viewer). */
	public static boolean recapMixin(String mixinClassName) {
		return mixinClassName.contains(".mixin.clips.") || mixinClassName.contains(".mixin.pov.")
			|| mixinClassName.endsWith(".RecapDisplayMixin");
	}
}

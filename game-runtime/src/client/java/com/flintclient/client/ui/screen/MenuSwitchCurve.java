package com.flintclient.client.ui.screen;

/**
 * The menu switch's one move, Flint <-> Vanilla, the same both ways (lead 12-22, round 5). Three parts run on one clock,
 * whichever menu is leaving:
 * <ul>
 * <li>The leaving menu's words (logo, splash, buttons, icons, lines and labels, all on one alpha) go over the first
 * {@link #OUT_END} of the move (0-120 ms of 300), on an ease-out.</li>
 * <li>The backgrounds cross over the whole move (0-300 ms) on a smoothstep: the same share of the picked menu's background at
 * every moment, both ways.</li>
 * <li>The arriving menu's words come in over {@link #IN_START}..1 (135-300 ms), on an ease-out, once the leaving ones have
 * gone.</li>
 * </ul>
 * Minecraft's own title gets its words' alpha from its own fade (its widgets, logo, splash and lines together), apart from its
 * panorama, so the move is the same whichever menu leaves. Nothing scales or glides. Both menus' words go through
 * {@link #words}: Minecraft's text shader drops text fainter than a tenth, so below that the whole layer goes, its icons with
 * its text (review 12-22: the labels were cut while the icons still showed). {@code t} is the switch's progress, 0..1, linear in
 * time. Pure.
 */
final class MenuSwitchCurve {
	/** The leaving menu's words are gone by this share of the move (120 ms of 300). */
	static final float OUT_END = 0.4F;
	/** The arriving menu's words start here (135 ms of 300) and land at the end. */
	static final float IN_START = 0.45F;
	/** Fainter than this, text isn't drawn (Minecraft's text shader discards it), so neither is the rest of its layer. */
	static final float TEXT_CUT = 0.1F;

	private MenuSwitchCurve() {
	}

	/**
	 * The leaving menu's words: 1 to 0 over 0..{@link #OUT_END}, ease-out (quadratic: fast start, soft landing; seen to about
	 * 80 ms, past the text cut, gone at 120).
	 */
	static float leaving(float t) {
		float u = 1.0F - clamp(t / OUT_END);
		return u * u;
	}

	/** The arriving menu's words: 0 to 1 over {@link #IN_START}..1, ease-out (cubic). */
	static float arriving(float t) {
		return easeOut(phase(t, IN_START));
	}

	/** How much of the picked menu's background shows: 0 to 1 over the whole move (smoothstep), the same both ways. */
	static float scene(float t) {
		float x = clamp(t);
		return x * x * (3.0F - 2.0F * x);
	}

	/** A layer's words at {@code alpha}, as drawn: nothing below {@link #TEXT_CUT} (where its text would be cut), else as is. */
	static float words(float alpha) {
		return alpha < TEXT_CUT ? 0.0F : Math.min(1.0F, alpha);
	}

	/** {@code t}'s progress through the part of the move after {@code from} (0..1). */
	static float phase(float t, float from) {
		return clamp((t - from) / (1.0F - from));
	}

	/** Ease-out cubic on 0..1 (clamped): fast start, soft landing. */
	static float easeOut(float x) {
		float u = 1.0F - clamp(x);
		return 1.0F - u * u * u;
	}

	private static float clamp(float x) {
		return x < 0.0F ? 0.0F : x > 1.0F ? 1.0F : x;
	}
}

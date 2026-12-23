package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.Canvas;

/**
 * The kit's only chip styles (owner-eye #5: at most two in the whole UI). Every chip-shaped thing paints through here: filter
 * chips ({@link DsChip}), tags ({@link DsBadge}), key caps ({@link DsKeyCap}) and count badges. Both are flat, with 8 px
 * corners ({@link Ds#rControl}) and a 1 px border; no glow, no gradient, no second accent.
 *
 * <ul>
 *   <li>{@link #NEUTRAL}: a faint ink fill, the strong neutral line, secondary text. Filters at rest, "3 in 1", key caps.</li>
 *   <li>{@link #ACCENT}: an accent-outline chip, a faint accent fill, the accent line, the accent's text. "New", a selected
 *   filter, a count that asks to be seen.</li>
 * </ul>
 *
 * Anything else that used to be a chip (a state such as "Live" or "Equipped", a warning, a price) is plain text
 * ({@link DsBadge}). Colours are read from {@link DsTheme} at paint time. Platform-free.
 */
public enum DsChipFace {
	NEUTRAL,
	ACCENT;

	/** The neutral chip's height (36 px at 1080p, a label line) and a tag's (30 px, a caption line), in units. */
	public static final float HEIGHT = 18;
	public static final float TAG_HEIGHT = 15;

	/** The face's fill at {@code hover} (0..1), see-through: it sits on any surface. */
	public int fill(float hover) {
		// The accent chip's fill is the theme's own soft accent (selected chips), a step deeper under the pointer: flat, no wash.
		return this == ACCENT ? DsTheme.mix(DsTheme.ACCENT_SOFT, DsTheme.ACCENT_LINE, 0.15F * hover) : DsTheme.mix(DsTheme.HOVER, DsTheme.SELECTED, hover);
	}

	/** The face's 1 px border at {@code hover}. */
	public int edge(float hover) {
		return this == ACCENT ? DsTheme.mix(DsTheme.ACCENT_LINE, DsTheme.ACCENT_MARK, hover) : DsTheme.mix(DsTheme.LINE_STRONG, DsTheme.LINE_FOCUS, hover);
	}

	/** The face's words and icon (4.5:1 on its fill on any surface). */
	public int ink(float hover) {
		return this == ACCENT ? DsTheme.CHIP_ACCENT_INK : DsTheme.mix(DsTheme.CHIP_INK, DsTheme.TEXT, hover);
	}

	/** The corner radius: the control radius, 8 px. */
	public static float radius() {
		return Ds.rControl();
	}

	/** Paints the face's box at ({@code x}, {@code y}) {@code w} × {@code h} units. */
	public void paint(Canvas c, float x, float y, float w, float h, float hover) {
		DsPaint.surface(c, x, y, w, h, radius(), fill(hover), edge(hover));
	}

	/**
	 * Paints the face over an opaque {@code base} (a chip that overlaps another control's corner, a count badge): the fill is laid
	 * on the base first, so nothing beneath shows through.
	 */
	public void paintOn(Canvas c, float x, float y, float w, float h, float hover, int base) {
		DsPaint.surface(c, x, y, w, h, radius(), DsTheme.over(base | 0xFF000000, fill(hover)), edge(hover));
	}

	/** The neutral face eased {@code t} of the way to the accent face (a filter being selected), at {@code hover}. */
	public static int mixFill(float t, float hover) {
		return DsTheme.mix(NEUTRAL.fill(hover), ACCENT.fill(hover), t);
	}

	public static int mixEdge(float t, float hover) {
		return DsTheme.mix(NEUTRAL.edge(hover), ACCENT.edge(hover), t);
	}

	public static int mixInk(float t, float hover) {
		return DsTheme.mix(NEUTRAL.ink(hover), ACCENT.ink(hover), t);
	}
}

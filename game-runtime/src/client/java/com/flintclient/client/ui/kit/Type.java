package com.flintclient.client.ui.kit;

import com.flintclient.client.render.FlintFonts;
import com.flintclient.client.render.FontFace;
import com.flintclient.client.render.ScaledFont;

/**
 * The Control Center's type scale: Inter (and Outfit for the wordmark) at exact sizes in UI units, each rasterised for
 * the interface scale it is drawn at ({@link ScaledFont}), so text is crisp at every size. Hierarchy comes from
 * these sizes and weights, not from boxes. Nothing is drawn smaller than 5.4 units.
 *
 * <p>Mapped to the kit ramp's cap heights ({@code ds.DsType}, 12-20) at this kit's automatic scale ({@link UiScale#automatic}: 3 at
 * 1080p): body, labels, names and buttons 6.7 units (14 px capitals at 1080p, as DsType's body), titles 7.7 (16 px, DsType's
 * TITLE), meta, notes and status 5.4 (11.3 px, DsType's CAPTION). Page titles were already above the ramp's and are kept.
 */
public final class Type {
	private Type() {
	}

	/** Step titles in first-time setup (SemiBold 10). */
	public static final FontFace HEADLINE = ScaledFont.of(FlintFonts.HEADING, 10.0F);
	/** Page and module titles (SemiBold 9.5). */
	public static final FontFace DISPLAY = ScaledFont.of(FlintFonts.HEADING, 9.5F);
	/** Preset names in setup, dialog titles (SemiBold 7). */
	public static final FontFace TITLE = ScaledFont.of(FlintFonts.HEADING, 7.7F);
	/** Card names (SemiBold 6.7). */
	public static final FontFace CARD = ScaledFont.of(FlintFonts.STRONG, 6.7F);
	/** Row and layout names (SemiBold 6.7). */
	public static final FontFace NAME = ScaledFont.of(FlintFonts.STRONG, 6.7F);
	/** Main tabs (Medium 6.7). */
	public static final FontFace TAB = ScaledFont.of(FlintFonts.LABEL, 6.7F);
	/** Button labels (SemiBold 6.7). */
	public static final FontFace BUTTON = ScaledFont.of(FlintFonts.STRONG, 6.7F);
	/** Setting labels and options (Medium 6.7). */
	public static final FontFace LABEL = ScaledFont.of(FlintFonts.LABEL, 6.7F);
	/** Section tabs (Medium 6.7). */
	public static final FontFace SECTION = ScaledFont.of(FlintFonts.LABEL, 6.7F);
	/** Explanations (Regular 6.7). */
	public static final FontFace BODY = ScaledFont.of(FlintFonts.SMALL, 6.7F);
	/** Summaries, live values, values beside sliders (Medium 5.4). */
	public static final FontFace META = ScaledFont.of(FlintFonts.LABEL, 5.4F);
	/** Small notes and status lines (Regular 5.4). */
	public static final FontFace NOTE = ScaledFont.of(FlintFonts.SMALL, 5.4F);
	/** Status lines in emphasis (Medium 5.4). */
	public static final FontFace STATUS = ScaledFont.of(FlintFonts.LABEL, 5.4F);
	/** Section headers in capitals (SemiBold 5.4, tracked {@link #OVERLINE_TRACKING}). */
	public static final FontFace OVERLINE = ScaledFont.of(FlintFonts.STRONG, 5.4F);
	public static final float OVERLINE_TRACKING = 0.10F;
	/** "FLINT" beside the mark (Outfit Bold 6.6, tracked {@link #WORDMARK_TRACKING}). */
	public static final FontFace WORDMARK = ScaledFont.of(FlintFonts.WORDMARK, 6.6F);
	public static final float WORDMARK_TRACKING = 0.18F;

	/** A single line's height for a face: about 1.35 × its size. */
	public static float lineHeight(FontFace face) {
		return face.size() * 1.35F;
	}
}

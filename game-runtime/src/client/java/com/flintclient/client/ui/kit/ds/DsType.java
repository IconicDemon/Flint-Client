package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.FlintFonts;
import com.flintclient.client.render.FontFace;
import com.flintclient.client.render.ScaledFont;
import com.flintclient.client.render.TextLine;

/**
 * The 1.0.9 kit's type scale: Poppins, the Flint app's face, at five sizes, each rasterised for the scale it is drawn at
 * ({@link ScaledFont}), so text is crisp at every scale on every line (1.8.9 draws the same TrueType faces itself). Hierarchy
 * comes from size and weight, never from boxes or capitals. No Minecraft pixel font in any Flint menu: only the HUD seen while
 * playing keeps it.
 *
 * <p>The ramp (12-20 lead ruling, measured at 1080p): sizes are in units, and the kit draws at
 * {@code halfStep(windowH / 540)} pixels per unit (1.5 at 720p and below, 2 at 1080p). Body text's capitals are 14 px at 1080p
 * and 10.5 px at 720p; Poppins' capitals are 0.698 of its size. Every other Flint ramp maps to these cap heights.
 */
public final class DsType {
	/** 16 px Medium at 1080p: key caps, badges, counts. */
	public static final FontFace CAPTION = ScaledFont.exact(FlintFonts.KIT_MEDIUM, 8.0F);
	/** 20 px Regular: descriptions, body text, meta. */
	public static final FontFace BODY = ScaledFont.exact(FlintFonts.KIT_REGULAR, 10.0F);
	/** 20 px Medium: row labels, controls, tabs, buttons. */
	public static final FontFace LABEL = ScaledFont.exact(FlintFonts.KIT_MEDIUM, 10.0F);
	/** 20 px SemiBold: emphasised labels, the primary button. */
	public static final FontFace STRONG = ScaledFont.exact(FlintFonts.KIT_SEMIBOLD, 10.0F);
	/** 23 px SemiBold: section and card titles, dialog titles, empty-state titles. */
	public static final FontFace TITLE = ScaledFont.exact(FlintFonts.KIT_SEMIBOLD, 11.5F);
	/** 27 px SemiBold: page titles. */
	public static final FontFace HEADLINE = ScaledFont.exact(FlintFonts.KIT_SEMIBOLD, 13.5F);
	/** 34 px SemiBold: hero names, item names and big numbers. */
	public static final FontFace DISPLAY = ScaledFont.exact(FlintFonts.KIT_SEMIBOLD, 17.0F);
	/** Every face above (the title screen makes them ahead at the GUI scale, so a kit screen's first frame makes no font). */
	public static final java.util.List<FontFace> ALL = java.util.List.of(CAPTION, BODY, LABEL, STRONG, TITLE, HEADLINE, DISPLAY);

	/** The ramp's sizes in units and their line heights, smallest first (direction A's size/leading ratios kept). */
	private static final float[] SIZES = {8.0F, 10.0F, 11.5F, 13.5F, 17.0F};
	private static final float[] LINES = {11.0F, 14.5F, 16.5F, 18.0F, 21.5F};

	private DsType() {
	}

	/** A line of {@code text} in {@code face}: make it once, keep it in a field and {@link TextLine#set} it. */
	public static TextLine line(FontFace face, String text) {
		return new TextLine(face, text);
	}

	/**
	 * One line's height for {@code face} in units: the ramp's 8/11, 10/14.5, 11.5/16.5, 13.5/18 and 17/21.5; any other size
	 * 1.4 × the size, on half units.
	 */
	public static float lineHeight(FontFace face) {
		return lineHeight(face.size());
	}

	/** {@link #lineHeight(FontFace)} for a size in units. Pure. */
	public static float lineHeight(float size) {
		for (int i = 0; i < SIZES.length; i++) {
			if (Math.abs(size - SIZES[i]) < 0.05F) {
				return LINES[i];
			}
		}
		return Math.round(size * 1.4F * 2) / 2.0F;
	}
}

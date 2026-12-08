package com.flintclient.client.render;

/**
 * Sharp half-step GUI scaling, the decisions and the arithmetic (no Minecraft, no GL: shared by every line and tested). At a
 * half-step GUI scale (0.5, 1.5, 2.5, 3.5) Minecraft's pixel-art GUI drawn straight at the fraction comes out uneven (at 2.5 one
 * texel is 2 pixels, the next 3): jagged text and item icons. Instead the vanilla GUI is drawn at the next whole scale ({@link
 * #drawScale}: 3 for 2.5) into a target {@code guiWidth * whole} x {@code guiHeight * whole} pixels, larger than the window, and
 * shrunk onto the window by an exact area (box) filter ({@link #weight}): every texel covers the same 2.5 pixels, edges get at
 * most one blended pixel. Never the other way round (a smaller target stretched up is soft everywhere).
 *
 * <p>Off by default: half steps draw straight at the fraction with nearest texels (crisp, like a plain fractional-scale mod;
 * the shrunk pass looks soft next to it). Opt in with {@code -Dflint.sharpGui=true}. Never at whole scales (nothing to fix).
 */
public final class SharpGui {
	/** {@code -Dflint.sharpGui=true} turns the pass on for the session (default off: drawing direct is crisper). */
	private static final boolean ENABLED = "true".equalsIgnoreCase(System.getProperty("flint.sharpGui"));

	private SharpGui() {
	}

	/** Whether the pass is allowed this session ({@code -Dflint.sharpGui}). */
	public static boolean enabled() {
		return ENABLED;
	}

	/**
	 * The whole scale the vanilla GUI is drawn at for the GUI scale {@code scale} (window pixels per GUI unit): the next whole
	 * number above a fraction ({@code ceil}: 3 for 2.5, 2 for 1.5, 1 for 0.5), or 0 when {@code scale} is whole or not set (no
	 * pass: Minecraft's own scales are already even).
	 */
	public static int drawScale(double scale) {
		if (!(scale > 0) || Double.isInfinite(scale)) {
			return 0;
		}
		double whole = Math.ceil(scale);
		if (whole - scale < 1e-6) {
			return 0;
		}
		return (int) whole;
	}

	/** The target's size along one axis: {@code guiUnits * whole}, at least 1. */
	public static int targetSize(int guiUnits, int whole) {
		return Math.max(1, guiUnits * Math.max(1, whole));
	}

	/**
	 * Target texels per window pixel along one axis ({@code target / window}, above 1): the filter's footprint. At 2.5 on a
	 * 1920-pixel window (768 GUI units, 2304 texels) it is 1.2.
	 */
	public static float footprint(int targetSize, int windowSize) {
		return windowSize > 0 ? (float) targetSize / windowSize : 1F;
	}

	/**
	 * How much of texel {@code texel} (the span {@code [texel, texel + 1)}) window pixel {@code pixel} covers, along one axis, with
	 * a footprint of {@code scale} texels per pixel: the box filter's weight before normalising (the pixel's span is {@code
	 * [pixel * scale, (pixel + 1) * scale)}). The shader ({@code control.fx.SuperSampleGl}) does the same sum in two dimensions.
	 */
	public static float weight(int pixel, int texel, float scale) {
		float a = pixel * scale;
		float b = (pixel + 1) * scale;
		return Math.max(0F, Math.min(b, texel + 1F) - Math.max(a, texel));
	}

	/**
	 * Whether a GUI pipeline (its location, e.g. {@code minecraft:pipeline/crosshair}) blends against what is already on the
	 * screen in a way a separate target can't reproduce (inverting, darkening or adding to the colour behind it): drawn straight
	 * onto the window, after what was drawn before it is shrunk there. The crosshair, inverted GUI rectangles, text selection
	 * highlights, the vignette (on transparent black it would turn the whole target opaque black) and the nausea overlay.
	 */
	public static boolean drawsAgainstScreen(String pipelineLocation) {
		if (pipelineLocation == null) {
			return false;
		}
		return pipelineLocation.endsWith("pipeline/crosshair") || pipelineLocation.endsWith("pipeline/gui_invert")
			|| pipelineLocation.endsWith("pipeline/gui_text_highlight") || pipelineLocation.endsWith("pipeline/vignette")
			|| pipelineLocation.endsWith("pipeline/gui_nausea_overlay");
	}
}

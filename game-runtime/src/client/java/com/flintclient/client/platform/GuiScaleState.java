package com.flintclient.client.platform;

/**
 * The fractional GUI scale the GUI Scale module is applying now, or 0 when the scale is a whole number (Minecraft's own scales)
 * or the module is off. Written while Minecraft fits its GUI to the window (the {@code resizeGui} hook), read by Minecraft's
 * {@code Window} (to size the GUI to the fraction) and by {@link Frame} (so Flint's own drawing lands on whole window pixels at
 * the fraction, as crisp as at a whole scale). One value, render thread; a plain field is enough. Platform class (see
 * {@link Clock}).
 *
 * <p>Another mod can size the GUI to a fraction too (Better GUI Scale on 1.21.11): the window then keeps a whole GUI scale while
 * its GUI size is the fraction's. {@link #foreign} is that mod's exact scale (its hooks in {@code thirdparty/mixin} report it),
 * and {@link #foreignSupersampled} whether it draws the GUI into a smaller picture of its own at the whole scale and stretches
 * that over the window (its "smooth" mode), so Flint draws on that picture's pixels then.
 */
public final class GuiScaleState {
	private static double fractional;
	private static double foreign;
	private static boolean foreignSupersampled;

	private GuiScaleState() {
	}

	/** The fractional scale to draw the GUI at ({@code > 0}), or 0 for a whole scale or when the module is off. */
	public static double fractional() {
		return fractional;
	}

	public static void setFractional(double scale) {
		fractional = scale > 0 ? scale : 0;
	}

	/** Another mod's fractional GUI scale ({@code > 0}), or 0: none, or it is at a whole scale. */
	public static double foreign() {
		return foreign;
	}

	public static void setForeign(double scale) {
		foreign = scale > 0 && !Double.isNaN(scale) && !Double.isInfinite(scale) ? scale : 0;
	}

	/** Whether that mod draws its frames' GUI offscreen at the whole scale (unless Flint has it draw a Flint screen's frame directly). */
	public static boolean foreignSupersampled() {
		return foreignSupersampled;
	}

	public static void setForeignSupersampled(boolean on) {
		foreignSupersampled = on;
	}

	/**
	 * Pixels per GUI unit of what the GUI is drawn into, exactly ({@code Frame.windowGuiRatio}): never assumes the window's
	 * whole GUI scale is {@code framebuffer / guiScaledWidth}.
	 * <ul>
	 * <li>The GUI Scale module at a half step ({@code own > 0}): the window's pixels over its GUI width (the projection Flint sets).
	 * <li>Another mod's fraction ({@code foreign > 0}): drawn straight to the window, its exact scale (the projection it sets);
	 * drawn into its own smaller picture ({@code supersampled}), that picture's pixels per unit, the whole scale.
	 * <li>A GUI size Minecraft's whole scale doesn't give ({@code guiScaledWidth != ceil(framebuffer / guiScale)}: an unknown mod
	 * sized it): the window's pixels over the GUI width.
	 * <li>Otherwise Minecraft's whole scale, exactly as before.
	 * </ul>
	 */
	public static float ratio(double own, double foreign, boolean supersampled, int framebufferWidth, int guiScaledWidth, int guiScale) {
		int whole = Math.max(1, guiScale);
		if (own > 0) {
			return guiScaledWidth > 0 ? Math.max(1.0F, (float) framebufferWidth / guiScaledWidth) : whole;
		}
		if (foreign > 0) {
			return supersampled ? whole : (float) Math.max(0.25, foreign);
		}
		if (guiScaledWidth > 0 && framebufferWidth > 0 && guiScaledWidth != (framebufferWidth + whole - 1) / whole) {
			return Math.max(0.25F, (float) framebufferWidth / guiScaledWidth);
		}
		return whole;
	}
}

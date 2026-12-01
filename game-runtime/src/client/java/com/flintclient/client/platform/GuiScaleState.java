package com.flintclient.client.platform;

/**
 * The fractional GUI scale the GUI Scale module is applying now, or 0 when the scale is a whole number (Minecraft's own scales)
 * or the module is off. Written while Minecraft fits its GUI to the window (the {@code resizeGui} hook), read by Minecraft's
 * {@code Window} (to size the GUI to the fraction) and by {@link Frame} (so Flint's own drawing lands on whole window pixels at
 * the fraction, as crisp as at a whole scale). One value, render thread; a plain field is enough. Platform class (see
 * {@link Clock}).
 */
public final class GuiScaleState {
	private static double fractional;

	private GuiScaleState() {
	}

	/** The fractional scale to draw the GUI at ({@code > 0}), or 0 for a whole scale or when the module is off. */
	public static double fractional() {
		return fractional;
	}

	public static void setFractional(double scale) {
		fractional = scale > 0 ? scale : 0;
	}
}

package com.flintclient.client.control.feature;

/**
 * Where the crosshair's centre goes: the window's true middle in whole pixels ({@code pixels / 2}), where the game aims. The GUI's
 * own middle ({@code gui / 2} in whole GUI units) is a pixel off it at some window sizes, such as 1366 wide at GUI scale 2 or
 * 1600 at scale 3; at the common ones (1920 by 1080 at any scale) the two agree.
 */
public final class CrosshairCentre {
	private CrosshairCentre() {
	}

	/** How far, in GUI units, the window's middle ({@code pixels} wide) is from the GUI's middle ({@code gui} units wide). */
	public static float shift(int pixels, int gui) {
		if (pixels <= 0 || gui <= 0) {
			return 0;
		}
		double perUnit = (double) pixels / gui;
		// Minecraft rounds the GUI's size up (1600 at scale 3 is 534 units): the whole scale it was made with.
		if (Math.abs(perUnit - Math.rint(perUnit)) < 0.02) {
			perUnit = Math.rint(perUnit);
		}
		return (float) ((pixels / 2) / perUnit - gui / 2);
	}
}
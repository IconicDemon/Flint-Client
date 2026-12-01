package com.flintclient.client.control.feature;

import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.PlayerMods.Crosshair;

/**
 * Crosshair's colour by health: at full health its own colour, through the half health colour, to the low health colour at none.
 * Pure.
 */
public final class CrosshairHealth {
	public static final int OFF = 0;
	public static final int OWN = 1;
	public static final int TARGET = 2;

	private CrosshairHealth() {
	}

	/** The RGB colour at {@code fraction} of full health (0..1). */
	public static int rgb(ModuleState s, float fraction) {
		float f = Math.max(0, Math.min(1, fraction));
		int full = s.rgb(Crosshair.COLOR);
		int mid = s.rgb(Crosshair.HEALTH_MID);
		int low = s.rgb(Crosshair.HEALTH_LOW);
		return f >= 0.5F ? lerp(mid, full, (f - 0.5F) * 2) : lerp(low, mid, f * 2);
	}

	private static int lerp(int a, int b, float t) {
		int r = Math.round(((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * t);
		int g = Math.round(((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * t);
		int bl = Math.round((a & 255) + ((b & 255) - (a & 255)) * t);
		return r << 16 | g << 8 | bl;
	}
}

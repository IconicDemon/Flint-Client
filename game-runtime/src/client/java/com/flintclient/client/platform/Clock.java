package com.flintclient.client.platform;

import net.minecraft.util.Util;

/**
 * The time Flint's screens animate by: Minecraft's own monotonic clock. One of the platform classes (this package): the
 * shared menu, kit and canvas reach the game only through them, and each engine has its own file of the same name (26.x and
 * 1.21.x here, 1.8.9 in src/mc189/java), so the shared code compiles unchanged on every line (docs/LEGACY189_SHARED_MENU_PLAN.md).
 */
public final class Clock {
	/** The held time (see {@link #hold}); -1: live. */
	private static volatile long heldMillis = -1;
	private static volatile long heldNanos;

	private Clock() {
	}

	/** Milliseconds on a monotonic clock (only differences mean anything). */
	public static long millis() {
		long held = heldMillis;
		return held >= 0 ? held : Util.getMillis();
	}

	/** Nanoseconds on the same clock. */
	public static long nanos() {
		return heldMillis >= 0 ? heldNanos : Util.getNanos();
	}

	/**
	 * Motion shots only (MenuQa, -Dflint.menuQa): holds this clock still, then moves it on by {@code advanceMillis} at a time, so
	 * a frame of the open or close motion can be captured at an exact moment; a negative value lets it run live again.
	 */
	public static synchronized void hold(long advanceMillis) {
		if (advanceMillis < 0) {
			heldMillis = -1;
			return;
		}
		if (heldMillis < 0) {
			heldNanos = Util.getNanos();
			heldMillis = heldNanos / 1_000_000L;
		}
		heldMillis += advanceMillis;
		heldNanos += advanceMillis * 1_000_000L;
	}
}

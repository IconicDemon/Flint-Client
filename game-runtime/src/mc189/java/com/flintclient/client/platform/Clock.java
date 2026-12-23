package com.flintclient.client.platform;

/**
 * The time Flint's screens animate by, on Minecraft 1.8.9: the JVM's monotonic clock (1.8.9's own {@code Minecraft.getTime}
 * reads LWJGL 2's timer, which is coarser). The platform classes of 1.8.9 (this folder) stand in for the 26.x ones of the same
 * names (src/client/java/.../platform), so the shared menu, kit and canvas compile unchanged here.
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
		return held >= 0 ? held : System.nanoTime() / 1_000_000L;
	}

	/** Nanoseconds on the same clock. */
	public static long nanos() {
		return heldMillis >= 0 ? heldNanos : System.nanoTime();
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
			heldNanos = System.nanoTime();
			heldMillis = heldNanos / 1_000_000L;
		}
		heldMillis += advanceMillis;
		heldNanos += advanceMillis * 1_000_000L;
	}
}

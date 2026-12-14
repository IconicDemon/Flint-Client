package com.flintclient.legacy.perf;

import java.util.concurrent.locks.LockSupport;

/**
 * Visual Polish's <b>Even frame pacing</b> on 1.8.9: the frame cap's wait ({@code Display.sync} at the end of the game loop,
 * {@code FramePacing189Mixin}) done as on the newer lines ({@code perf/FramePacer}, which 1.8.9's build doesn't compile): a park
 * for most of the wait, learning how late parks wake, then a short spin, with each deadline the last one plus one frame, so the
 * frames come evenly spaced and the cap is reached exactly. LWJGL 2's own {@code Display.sync} sleeps in whole milliseconds and
 * corrects its drift over several frames, so a capped 1.8.9 steps unevenly. A frame that came late by more than a frame starts
 * the count again. The cap itself is Minecraft's (Max Framerate, Dynamic FPS). Render thread only.
 */
public final class FramePacer189 {
	/** Spin at least this long at the end of a wait (a park can't be trusted closer than that). */
	private static final long SPIN_MARGIN_NS = 500_000L;
	/** Parks that overshoot by more than this are a stall (a hitch, the PC asleep), not the timer: not learned. */
	private static final long MAX_LEARNED_OVERSHOOT_NS = 25_000_000L;
	/** The longest learned overshoot (so a slow timer never turns the wait into a spin). */
	private static final long MAX_OVERSHOOT_NS = 2_000_000L;
	private static long deadline = System.nanoTime();
	private static long overshoot;
	private static int lastLimit;

	private FramePacer189() {
	}

	/**
	 * Waits until a frame's time at {@code fps} frames a second has passed since the last call, then runs {@code pollEvents}
	 * (when it waited): the input that came in during the wait reaches the next frame instead of the one after.
	 */
	public static void limit(int fps, Runnable pollEvents) {
		if (waitFor(fps) && pollEvents != null) {
			pollEvents.run();
		}
	}

	/** The window's events that came in while it waited, handed over now ({@code Display.processMessages}, LWJGL 2 and Pylon). */
	public static void pollEvents() {
		try {
			org.lwjgl.opengl.Display.processMessages();
		} catch (RuntimeException | LinkageError e) {
			// read by the next Display.update, as without pacing
		}
	}

	private static boolean waitFor(int fps) {
		long now = System.nanoTime();
		if (fps <= 0) {
			deadline = now;
			return false;
		}
		if (fps != lastLimit) {
			overshoot = 0;
			lastLimit = fps;
		}
		long period = 1_000_000_000L / fps;
		long target = deadline + period;
		if (now >= target) {
			// Late (the frame took longer than the cap allows): no wait; a little late keeps the cadence, more starts it again.
			deadline = now - target > period ? now : target;
			return false;
		}
		long remaining;
		while ((remaining = target - System.nanoTime()) > 0) {
			if (remaining > overshoot + SPIN_MARGIN_NS) {
				long asked = remaining - overshoot - SPIN_MARGIN_NS;
				long start = System.nanoTime();
				LockSupport.parkNanos(asked);
				long late = System.nanoTime() - start - asked;
				if (late > 0 && late < MAX_LEARNED_OVERSHOOT_NS) {
					overshoot = Math.min(MAX_OVERSHOOT_NS, (long) (0.1 * late + 0.9 * overshoot));
				}
			} else {
				Thread.onSpinWait();
			}
		}
		deadline = target;
		return true;
	}
}

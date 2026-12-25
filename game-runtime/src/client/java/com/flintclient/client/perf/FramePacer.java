package com.flintclient.client.perf;

import java.util.concurrent.locks.LockSupport;
import java.util.function.LongConsumer;

/**
 * An even frame cap for the Minecraft lines whose own cap waits in {@code glfwWaitEventsTimeout} (1.21.11 and older): that wait
 * wakes on the system timer's whole milliseconds (and early on every input event), so a capped frame rate's frames come
 * unevenly spaced (and a few FPS under the cap) and the camera's motion steps. Minecraft 26.1 replaced it with a sleep that stops short of the frame's
 * time by the sleeps' measured overshoot and spins the rest; this uses the same method (a park for most of the wait, learning
 * how late parks wake, then a short spin). Unlike both, each frame's deadline is the last deadline plus one frame (not the
 * moment the last wait ended), so the waits' own lateness never adds up: the cap is reached exactly instead of a few FPS
 * under it (Lite FPS and Advanced FPS Limiter fix the same two faults of the old wait). A frame that came late by more than a
 * frame starts the count again. The cap itself is Minecraft's (Max Framerate, Dynamic FPS); input is still read every
 * frame by Minecraft's own event poll. Render thread only.
 */
public final class FramePacer {
	/** Spin at least this long at the end of a wait (a park can't be trusted closer than that). */
	private static final long SPIN_MARGIN_NS = 500_000L;
	/** Parks that overshoot by more than this are a stall (a hitch, the PC asleep), not the timer: not learned. */
	private static final long MAX_LEARNED_OVERSHOOT_NS = 25_000_000L;
	/** The longest learned overshoot (so a slow timer never turns the wait into a spin). */
	private static final long MAX_OVERSHOOT_NS = 2_000_000L;
	/** The last frame's deadline. */
	private static long deadline = System.nanoTime();
	private static long overshoot;
	private static int lastLimit;

	private FramePacer() {
	}

	/** Waits until a frame's time at {@code fps} frames a second has passed since the last call. */
	public static void limit(int fps) {
		limit(fps, null);
	}

	/**
	 * As {@link #limit(int)}, then {@code pollEvents} once the wait is over (when there was one). Minecraft's own wait on these
	 * lines ({@code glfwWaitEventsTimeout}) hands over the mouse and keyboard events that come in while it waits, and the next
	 * frame's input poll ({@code MouseHandler.handleAccumulatedMovement}, the tick's keys) comes before the next event poll in
	 * {@code flipFrame}: a plain sleep would leave a move made during the wait for the frame after (up to one frame later, 16 ms
	 * at 60 FPS). Polling right after the wait is what 26.1 and newer do (their sleep, then {@code RenderSystem.pollEvents} at the
	 * top of the game loop): the same input reaches the same frame as without Flint.
	 */
	public static void limit(int fps, Runnable pollEvents) {
		limit(fps, pollEvents, null);
	}

	/**
	 * As {@link #limit(int, Runnable)}, with the coarse part of the wait spent in {@code waitEvents} (nanoseconds) instead of a
	 * plain park: on the GLFW lines {@code glfwWaitEventsTimeout}, as Minecraft's own wait, so a mouse move or key that comes in
	 * while the frame waits is handled the moment it arrives (QA 12-23, 1.21.11 at a 140 cap: with a park a posted mouse move waited
	 * for the post-wait poll, 2.08 ms median / 5.61 ms p90, against Minecraft's 0.14 / 0.92 ms). The wait still ends at the frame's
	 * even deadline (an event wakes it early and it waits again for the rest), then spins the last part and polls once, as before.
	 */
	public static void limit(int fps, Runnable pollEvents, LongConsumer waitEvents) {
		if (waitFor(fps, waitEvents) && pollEvents != null) {
			pollEvents.run();
		}
	}

	/** The wait itself: true when it waited (the frame came early), false when there was nothing to wait for. */
	private static boolean waitFor(int fps, LongConsumer waitEvents) {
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
				if (waitEvents != null) {
					waitEvents.accept(asked);
				} else {
					LockSupport.parkNanos(asked);
				}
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

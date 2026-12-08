package com.flintclient.client.control.fx;

import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL33;

/**
 * How long the graphics card spent on the world pass, for Render quality's Auto ({@link AutoScale}): a GL timer query around
 * the world each frame, read back a few frames later without ever waiting on the card. With a frame cap or VSync the frame
 * rate alone can't show how much room is left; this can. Render thread; a GL without timer queries simply reports nothing.
 */
public final class GpuTimer {
	private static final int TIME_ELAPSED = 0x88BF;
	private static final int CURRENT_QUERY = 0x8865;
	private static final int RESULT = 0x8866;
	private static final int RESULT_AVAILABLE = 0x8867;
	private static final int[] QUERIES = new int[4];
	private static final boolean[] PENDING = new boolean[4];
	private static boolean made;
	// Off from the start when another mod draws instead of OpenGL (VulkanMod: ModConflicts): its GL calls would crash the game.
	private static boolean failed = !com.flintclient.client.ModConflicts.openGl();
	private static int next;
	private static int active = -1;
	private static long last = -1;

	private GpuTimer() {
	}

	/** Before the world pass. */
	public static void begin() {
		if (failed || active >= 0) {
			return;
		}
		try {
			if (!made) {
				for (int i = 0; i < QUERIES.length; i++) {
					QUERIES[i] = GL15.glGenQueries();
				}
				made = true;
			}
			for (int i = 0; i < QUERIES.length; i++) {
				if (PENDING[i] && GL15.glGetQueryObjecti(QUERIES[i], RESULT_AVAILABLE) != 0) {
					last = GL33.glGetQueryObjecti64(QUERIES[i], RESULT);
					PENDING[i] = false;
				}
			}
			// Minecraft's own frame timer (F3's GPU %, the profiler) may be timing the whole frame: GL allows one timer query at a
			// time, and ending ours would end Minecraft's early. Then this frame isn't timed.
			if (!PENDING[next] && GL15.glGetQueryi(TIME_ELAPSED, CURRENT_QUERY) == 0) {
				GL15.glBeginQuery(TIME_ELAPSED, QUERIES[next]);
				active = next;
			}
		} catch (RuntimeException | LinkageError e) {
			failed = true;
		}
	}

	/** After the world pass. */
	public static void end() {
		if (active < 0) {
			return;
		}
		try {
			GL15.glEndQuery(TIME_ELAPSED);
			PENDING[active] = true;
			next = (active + 1) % QUERIES.length;
		} catch (RuntimeException | LinkageError e) {
			failed = true;
		} finally {
			active = -1;
		}
	}

	/** The latest world pass the card finished, in nanoseconds; -1 when none is known. */
	public static long lastNanos() {
		return last;
	}
}

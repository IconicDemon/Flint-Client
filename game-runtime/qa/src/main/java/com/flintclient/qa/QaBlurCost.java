package com.flintclient.qa;

import java.util.Arrays;
import java.util.Locale;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL33;

/**
 * What the Motion Blur's own passes cost each frame, on the graphics card and on the render thread: GL timestamps written at
 * the start and the end of {@code MotionBlur.early} and {@code MotionBlur.late} (QaBlurCostMixin), read back a few frames
 * later without waiting on the card. Steps: {@code call com.flintclient.qa.QaBlurCost.start}, then {@code frames ...}, then
 * {@code call com.flintclient.qa.QaBlurCost.report NAME}. Unlike frame times, the card's time is the same on a busy machine.
 * Dev only; render thread only.
 */
public final class QaBlurCost {
	private static final int SLOTS = 16;
	// macOS's OpenGL reads GL_TIMESTAMP counters as 0: there each pass is timed with a GL_TIME_ELAPSED query instead.
	private static final boolean ELAPSED = System.getProperty("os.name", "").startsWith("Mac");
	private static final int MAX = 200_000;
	private static final int[] BEGIN = new int[SLOTS];
	private static final int[] END = new int[SLOTS];
	private static final boolean[] PENDING = new boolean[SLOTS];
	private static final long[] GPU = new long[MAX];
	private static final long[] CPU = new long[MAX];
	private static int gpuCount;
	private static int cpuCount;
	private static boolean made;
	private static boolean recording;
	private static boolean failed;
	private static int next;
	private static int open = -1;
	private static long cpuStart;
	private static int skipped;

	private QaBlurCost() {
	}

	/** Starts recording (the step before a {@code frames} step). */
	public static String start() {
		gpuCount = 0;
		cpuCount = 0;
		skipped = 0;
		// GL timer queries need OpenGL on this thread: on the Vulkan backend there is none and a GL call aborts the JVM.
		try {
			org.lwjgl.opengl.GL.getCapabilities();
		} catch (IllegalStateException e) {
			recording = false;
			return "blurcost skipped: no OpenGL on the render thread (Vulkan backend); run it with --graphicsBackend opengl";
		}
		recording = true;
		return "blurcost recording";
	}

	/** At the head of MotionBlur.early or MotionBlur.late. */
	public static void begin() {
		if (!recording || failed || open >= 0) {
			return;
		}
		try {
			if (!made) {
				for (int i = 0; i < SLOTS; i++) {
					BEGIN[i] = GL15.glGenQueries();
					END[i] = GL15.glGenQueries();
				}
				made = true;
			}
			int slot = next;
			if (PENDING[slot] && !collect(slot, false)) {
				skipped++;
				return;
			}
			if (ELAPSED) {
				GL15.glBeginQuery(GL33.GL_TIME_ELAPSED, BEGIN[slot]);
			} else {
				GL33.glQueryCounter(BEGIN[slot], GL33.GL_TIMESTAMP);
			}
			open = slot;
			cpuStart = System.nanoTime();
		} catch (RuntimeException | LinkageError e) {
			failed = true;
			FlintQa.log("blurcost: GL timer queries unavailable: " + e);
		}
	}

	/** At each return of MotionBlur.early or MotionBlur.late. */
	public static void end() {
		if (open < 0) {
			return;
		}
		long cpu = System.nanoTime() - cpuStart;
		int slot = open;
		open = -1;
		try {
			if (ELAPSED) {
				GL15.glEndQuery(GL33.GL_TIME_ELAPSED);
			} else {
				GL33.glQueryCounter(END[slot], GL33.GL_TIMESTAMP);
			}
			PENDING[slot] = true;
			next = (slot + 1) % SLOTS;
		} catch (RuntimeException | LinkageError e) {
			failed = true;
			return;
		}
		if (cpuCount < MAX) {
			CPU[cpuCount++] = cpu;
		}
	}

	private static boolean collect(int slot, boolean wait) {
		int last = ELAPSED ? BEGIN[slot] : END[slot];
		if (!wait && GL15.glGetQueryObjecti(last, GL15.GL_QUERY_RESULT_AVAILABLE) == 0) {
			return false;
		}
		long gpu = ELAPSED ? GL33.glGetQueryObjecti64(BEGIN[slot], GL15.GL_QUERY_RESULT)
			: GL33.glGetQueryObjecti64(END[slot], GL15.GL_QUERY_RESULT) - GL33.glGetQueryObjecti64(BEGIN[slot], GL15.GL_QUERY_RESULT);
		PENDING[slot] = false;
		if (gpuCount < MAX && gpu >= 0) {
			GPU[gpuCount++] = gpu;
		}
		return true;
	}

	/** Stops recording and reports: per call of early/late, the card's and the render thread's time. */
	public static String report(String name) {
		recording = false;
		if (made && !failed) {
			for (int i = 0; i < SLOTS; i++) {
				if (PENDING[i]) {
					collect(i, true);
				}
			}
		}
		return String.format(Locale.ROOT, "blurcost %s calls=%d gpu mean=%.3fms median=%.3fms p99=%.3fms | cpu mean=%.3fms median=%.3fms p99=%.3fms skipped=%d",
			name, gpuCount, mean(GPU, gpuCount), pct(GPU, gpuCount, 0.5), pct(GPU, gpuCount, 0.99), mean(CPU, cpuCount), pct(CPU, cpuCount, 0.5),
			pct(CPU, cpuCount, 0.99), skipped);
	}

	private static double mean(long[] values, int n) {
		if (n == 0) {
			return 0;
		}
		double sum = 0;
		for (int i = 0; i < n; i++) {
			sum += values[i];
		}
		return sum / n / 1e6;
	}

	private static double pct(long[] values, int n, double p) {
		if (n == 0) {
			return 0;
		}
		long[] sorted = Arrays.copyOf(values, n);
		Arrays.sort(sorted);
		return sorted[Math.min(n - 1, (int) Math.floor(p * (n - 1)))] / 1e6;
	}
}

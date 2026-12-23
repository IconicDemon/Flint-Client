package com.flintclient.client.ui.kit;

import com.flintclient.client.FlintLog;

/**
 * How quickly a kit screen comes up and how much each of its frames costs, for the log: when the screen goes away, one
 * line with the time from opening to the end of its first frame's drawing, that drawing, and the slowest frame after
 * it with the count of frames over a 60 Hz frame's 16 ms (page switches and scrolling show up there). Two
 * {@code nanoTime} calls a frame and nothing allocated. Render thread.
 */
final class PaintMeter {
	/** A frame's worth of time at 60 Hz. */
	private static final long FRAME_NANOS = 16_000_000L;

	private long openedAt = -1;
	/** What the opening spent its time on ({@link OpenCost}), counted from {@link #opening} to the first frame's end. */
	private long @org.jspecify.annotations.Nullable [] costAtOpen;
	private String firstCost = "";
	private long firstFrame = -1;
	private long firstPaint;
	private long slowest;
	private int frames;
	private int slow;

	/**
	 * {@code -Dflint.kitBench=true}: every {@link #BENCH_FRAMES} frames one {@code Flint kit bench:} line with the screen's
	 * average and slowest drawing time and the bytes its drawing allocated per frame (HotSpot's per-thread counter, where the
	 * runtime has it), so a kit screen can be compared with the Right Shift home on the same machine. Off: nothing is read.
	 */
	static final boolean BENCH = Boolean.getBoolean("flint.kitBench");
	private static final int BENCH_FRAMES = 240;
	private String benchName = "screen";
	private long benchStartAlloc;
	private long benchNanos;
	private long benchSlowest;
	private long benchBytes;
	private int benchFrames;

	void benchName(String name) {
		benchName = name;
	}

	/** A frame's drawing starts (bench only). */
	void begin() {
		if (BENCH) {
			benchStartAlloc = Alloc.now();
		}
	}

	/** The screen is being opened (made, or shown again); the first call of an opening counts. */
	void opening() {
		if (openedAt < 0) {
			openedAt = System.nanoTime();
			costAtOpen = OpenCost.snapshot();
		}
	}

	/** One frame drawn, from {@code began} to {@code ended}. */
	void painted(long began, long ended) {
		long took = ended - began;
		if (BENCH) {
			bench(took);
		}
		if (frames++ == 0) {
			firstFrame = openedAt < 0 ? took : ended - openedAt;
			firstPaint = took;
			long[] before = costAtOpen;
			firstCost = before == null ? "" : OpenCost.since(before);
			return;
		}
		if (took > slowest) {
			slowest = took;
		}
		if (took > FRAME_NANOS) {
			slow++;
		}
	}

	/** The screen went away: one line if it drew anything, and a fresh count for its next opening. */
	void report(String screen) {
		if (frames > 0) {
			FlintLog.LOGGER.info("Flint {}: first frame {} ms after opening ({} ms drawing it); then {} frames, slowest {} ms, {} over 16 ms{}",
				screen, millis(firstFrame), millis(firstPaint), frames - 1, millis(slowest), slow,
				firstCost.isEmpty() ? "" : " (opening: " + firstCost + ")");
		}
		openedAt = -1;
		costAtOpen = null;
		firstCost = "";
		firstFrame = -1;
		firstPaint = 0;
		slowest = 0;
		frames = 0;
		slow = 0;
	}

	private void bench(long took) {
		long alloc = Alloc.now();
		if (alloc >= 0 && benchStartAlloc >= 0) {
			benchBytes += alloc - benchStartAlloc;
		}
		benchNanos += took;
		benchSlowest = Math.max(benchSlowest, took);
		if (++benchFrames >= BENCH_FRAMES) {
			FlintLog.LOGGER.info("Flint kit bench: {} avg {} us, slowest {} us, {} bytes allocated per frame over {} frames", benchName,
				benchNanos / benchFrames / 1000, benchSlowest / 1000, alloc >= 0 ? Long.toString(benchBytes / benchFrames) : "n/a", benchFrames);
			benchFrames = 0;
			benchNanos = 0;
			benchSlowest = 0;
			benchBytes = 0;
		}
	}

	/** The render thread's allocated bytes so far (HotSpot's counter), or -1 where the runtime has no such counter. */
	private static final class Alloc {
		private static final java.lang.management.@org.jspecify.annotations.Nullable ThreadMXBean BEAN = bean();

		private static java.lang.management.@org.jspecify.annotations.Nullable ThreadMXBean bean() {
			try {
				java.lang.management.ThreadMXBean b = java.lang.management.ManagementFactory.getThreadMXBean();
				return b instanceof com.sun.management.ThreadMXBean ? b : null;
			} catch (RuntimeException | LinkageError e) {
				return null;
			}
		}

		static long now() {
			java.lang.management.ThreadMXBean b = BEAN;
			if (b == null) {
				return -1;
			}
			try {
				return ((com.sun.management.ThreadMXBean) b).getCurrentThreadAllocatedBytes();
			} catch (RuntimeException | LinkageError e) {
				return -1;
			}
		}
	}

	private static String millis(long nanos) {
		return String.format(java.util.Locale.ROOT, "%.1f", nanos / 1_000_000.0);
	}
}

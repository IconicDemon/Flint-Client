package com.flintclient.client.perf;

import com.flintclient.client.FlintLog;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.util.Locale;
import javax.management.Notification;
import javax.management.NotificationEmitter;
import javax.management.NotificationListener;
import javax.management.openmbean.CompositeData;
import javax.management.openmbean.TabularData;

/**
 * The hitch recorder: every frame longer than {@value #DEFAULT_THRESHOLD_MS} ms ({@code -Dflint.hitchMs=N} sets another
 * threshold; QA uses 250) goes to the game log with its likely cause, so a player's log answers "why did it freeze".
 *
 * <ul>
 * <li>The render thread only stamps the time at the same point of every frame ({@link #frame}): a clock read, a volatile write
 * and a comparison. Nothing is allocated per frame.</li>
 * <li>A daemon watcher wakes every 100 ms. When the current frame has run past half the threshold it reads the render thread's
 * CPU time; past the threshold it looks at the render thread (its state, the lock it waits on and who holds it, its top frames,
 * its CPU time), twice more 200 ms apart, then once a second while the freeze lasts.</li>
 * <li>When the watcher itself wakes late, the whole game was held (a JVM safepoint, or the computer not running the game): a
 * freeze that is no thread's own work, which the line says.</li>
 * <li>Garbage collections arrive as the JVM's own notifications (on its notification thread) into a small ring: which collector,
 * pause or concurrent cycle, why, how long, and how full the heap was after it.</li>
 * <li>A moment after the long frame ends (so a collection's notification has arrived), the watcher writes one line: the frame's
 * length, the collections that overlapped it, what the render thread was doing, and a verdict.</li>
 * </ul>
 *
 * <p>Platform-free (java.lang.management only): every Minecraft line feeds it from its own frame hook, 1.8.9 included. At most
 * {@value #MAX_LINES} lines in ten minutes; the rest are counted in the next line.
 */
public final class HitchRecorder {
	public static final long DEFAULT_THRESHOLD_MS = 500;
	static final int MAX_LINES = 20;
	private static final long WINDOW_NANOS = 600_000_000_000L;
	private static final int GC_RING = 64;
	private static final int SAMPLES = 6;
	private static final int DEPTH = 24;

	private static final long THRESHOLD_NANOS = Math.max(50L, Long.getLong("flint.hitchMs", DEFAULT_THRESHOLD_MS)) * 1_000_000L;

	/** The time of the last frame boundary (System.nanoTime), written by the render thread every frame. */
	private static volatile long frameEnd;
	/** Frames finished this session (written by the render thread each frame; any thread reads it). */
	private static volatile long frames;
	private static volatile Thread renderThread;
	/** A long frame waiting to be written: its start and end (nanos); end 0 when none. Render thread writes, watcher reads. */
	private static volatile long hitchStart;
	private static volatile long hitchEnd;
	/** What is on screen, for the line ("in a world", a screen's name), set by the line's screen hook. */
	private static volatile String context = "starting";
	private static volatile boolean started;

	// ---- watcher-thread state ----
	private static final ThreadInfo[] SAMPLE_INFO = new ThreadInfo[SAMPLES];
	private static final long[] SAMPLE_AT = new long[SAMPLES];
	private static final long[] SAMPLE_CPU = new long[SAMPLES];
	private static int samples;
	/** The frame (by its start, the boundary before it) the looks belong to. */
	private static long sampledFrame;
	private static long nextSampleAt;
	/** The render thread's CPU time halfway to the threshold of the frame {@link #preFrame}, and when it was read. */
	private static long preFrame;
	private static long preCpu = -1;
	private static long preAt;
	private static long windowStart;
	private static int linesInWindow;
	private static int suppressed;
	private static volatile long total;
	/**
	 * When the watcher woke at least {@link #HELD_NANOS} later than it asked to: every thread of the game was held then (a JVM
	 * safepoint, whose threads were slow to reach it or whose collector took long, or the computer didn't run the game at all).
	 */
	private static final long HELD_NANOS = 50_000_000L;
	private static final int HELD_RING = 16;
	private static final long[] HELD_FROM = new long[HELD_RING];
	private static final long[] HELD_TO = new long[HELD_RING];
	private static int heldNext;

	// ---- garbage collections (notification thread writes, watcher reads; guarded by GC_LOCK) ----
	private static final Object GC_LOCK = new Object();
	private static final long[] GC_START = new long[GC_RING];
	private static final long[] GC_END = new long[GC_RING];
	private static final String[] GC_NAME = new String[GC_RING];
	private static final String[] GC_CAUSE = new String[GC_RING];
	private static final boolean[] GC_PAUSE = new boolean[GC_RING];
	private static final long[] GC_HEAP_AFTER = new long[GC_RING];
	private static final long[] GC_HEAP_MAX = new long[GC_RING];
	private static int gcNext;
	private static int gcCount;
	/** JVM uptime (ms) at {@link #baseNanos}: converts System.nanoTime to the uptime GcInfo reports in. */
	private static long baseUptimeMs;
	private static long baseNanos;

	private HitchRecorder() {
	}

	/**
	 * From the line's frame hook, once per frame on the render thread, at the same point of every frame: a frame is the interval
	 * between two calls. Allocation-free.
	 */
	public static void frame() {
		long now = System.nanoTime();
		long previous = frameEnd;
		frameEnd = now;
		frames = frames + 1;
		if (!started) {
			start();
		}
		if (previous != 0 && now - previous >= THRESHOLD_NANOS && hitchEnd == 0) {
			hitchStart = previous;
			hitchEnd = now;
		}
	}

	/** The screen hook: what the player is looking at, for the line ("in a world" with no screen, else the screen). */
	public static void context(String what) {
		context = what;
	}

	/**
	 * Frames finished this session (0 before the first, and on a line whose frame hook never ran): a busy render thread adds
	 * none, so another thread can tell a long frame from frames going by without something drawn. Any thread.
	 */
	public static long frames() {
		return frames;
	}

	/** Long frames seen this session (written or not). */
	public static long count() {
		return total;
	}

	/** On the first frame: the watcher starts (it sets up the rest itself, so the render thread only starts a thread). */
	private static synchronized void start() {
		if (started) {
			return;
		}
		started = true;
		renderThread = Thread.currentThread();
		Thread watcher = new Thread(HitchRecorder::watch, "Flint hitch watch");
		watcher.setDaemon(true);
		watcher.start();
	}

	// ---------- garbage collections ----------

	private static void listenToCollections() {
		NotificationListener listener = HitchRecorder::collected;
		for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
			if (bean instanceof NotificationEmitter emitter) {
				emitter.addNotificationListener(listener, null, null);
			}
		}
	}

	/** On the JVM's notification thread, once per collection (allocates there, never on the render thread). */
	private static void collected(Notification notification, Object handback) {
		if (!"com.sun.management.gc.notification".equals(notification.getType()) || !(notification.getUserData() instanceof CompositeData data)) {
			return;
		}
		try {
			String name = (String) data.get("gcName");
			String action = (String) data.get("gcAction");
			String cause = (String) data.get("gcCause");
			CompositeData info = (CompositeData) data.get("gcInfo");
			long startMs = (Long) info.get("startTime");
			long endMs = (Long) info.get("endTime");
			long after = 0;
			long max = 0;
			if (info.get("memoryUsageAfterGc") instanceof TabularData table) {
				for (Object row : table.values()) {
					if (row instanceof CompositeData entry && entry.get("value") instanceof CompositeData value && isHeapPool(String.valueOf(entry.get("key")))) {
						MemoryUsage usage = MemoryUsage.from(value);
						after += usage.getUsed();
						max += Math.max(0, usage.getMax());
					}
				}
			}
			long heapMax = Runtime.getRuntime().maxMemory();
			if (max <= 0 || max > heapMax) {
				max = heapMax;
			}
			boolean pause = isPause(name, action);
			synchronized (GC_LOCK) {
				int i = gcNext;
				GC_START[i] = startMs;
				GC_END[i] = endMs;
				GC_NAME[i] = name;
				GC_CAUSE[i] = cause;
				GC_PAUSE[i] = pause;
				GC_HEAP_AFTER[i] = after;
				GC_HEAP_MAX[i] = max;
				gcNext = (i + 1) % GC_RING;
				gcCount++;
			}
		} catch (RuntimeException e) {
			// a JVM whose notification differs: no attribution, never a failure
		}
	}

	/** Heap pools (not Metaspace, compressed class space or the code cache). */
	static boolean isHeapPool(String pool) {
		String p = pool.toLowerCase(Locale.ROOT);
		return !(p.contains("metaspace") || p.contains("code") || p.contains("class space"));
	}

	/**
	 * Whether a collection stops the program (a pause) rather than running beside it (a concurrent cycle): ZGC reports its
	 * pauses and cycles separately ("ZGC Minor Pauses", "ZGC Major Cycles"); G1's young and full collections are pauses, and its
	 * concurrent cycle reports only its two short pauses (remark, cleanup).
	 */
	static boolean isPause(String name, String action) {
		String n = name.toLowerCase(Locale.ROOT);
		if (n.contains("cycles")) {
			return false;
		}
		return !n.contains("concurrent") || (action != null && action.toLowerCase(Locale.ROOT).contains("pause"));
	}

	private static long uptimeMs(long nanos) {
		return baseUptimeMs + (nanos - baseNanos) / 1_000_000L;
	}

	// ---------- the watcher ----------

	private static void watch() {
		try {
			baseNanos = System.nanoTime();
			baseUptimeMs = ManagementFactory.getRuntimeMXBean().getUptime();
			listenToCollections();
		} catch (RuntimeException | LinkageError e) {
			FlintLog.LOGGER.info("Flint hitch recorder: no collection notifications here ({})", e.toString());
		}
		FlintLog.LOGGER.info("Flint hitch recorder: frames over {} ms are logged with their cause", THRESHOLD_NANOS / 1_000_000L);
		ThreadMXBean threads = ManagementFactory.getThreadMXBean();
		boolean cpu = false;
		try {
			cpu = threads.isThreadCpuTimeSupported() && threads.isThreadCpuTimeEnabled();
		} catch (UnsupportedOperationException e) {
			// no per-thread CPU time here
		}
		while (true) {
			try {
				long asleep = System.nanoTime();
				Thread.sleep(100);
				long now = System.nanoTime();
				if (now - asleep >= 100_000_000L + HELD_NANOS) {
					// woke late: the whole game was held (a sleeping thread can't come back to Java during a safepoint)
					HELD_FROM[heldNext] = asleep + 100_000_000L;
					HELD_TO[heldNext] = now;
					heldNext = (heldNext + 1) % HELD_RING;
				}
				long start = frameEnd;
				Thread render = renderThread;
				if (render != null && start != 0 && cpu && now - start >= THRESHOLD_NANOS / 2 && preFrame != start) {
					// halfway: the CPU time the freeze's share is measured from (no stack, no safepoint)
					preFrame = start;
					preCpu = threads.getThreadCpuTime(render.getId());
					preAt = System.nanoTime();
				}
				if (render != null && start != 0 && now - start >= THRESHOLD_NANOS) {
					sample(threads, cpu, render, start, now);
				}
				long end = hitchEnd;
				if (end != 0 && now - end >= 250_000_000L) {
					report(hitchStart, end);
					hitchEnd = 0;
				}
			} catch (InterruptedException e) {
				return;
			} catch (RuntimeException | LinkageError e) {
				FlintLog.LOGGER.warn("Flint hitch recorder stopped", e);
				return;
			}
		}
	}

	/** The render thread is in a long frame (started at {@code start}): a look now, two more 200 ms apart, then one a second. */
	private static void sample(ThreadMXBean threads, boolean cpu, Thread render, long start, long now) {
		if (sampledFrame != start) {
			sampledFrame = start;
			samples = 0;
			nextSampleAt = 0;
		}
		if (samples >= SAMPLES || now < nextSampleAt) {
			return;
		}
		ThreadInfo info = threads.getThreadInfo(render.getId(), DEPTH);
		long cpuNanos = cpu ? threads.getThreadCpuTime(render.getId()) : -1;
		if (info == null || frameEnd != start) {
			// the frame ended while the look waited (a collection pause holds every thread): not part of this freeze
			return;
		}
		SAMPLE_INFO[samples] = info;
		SAMPLE_AT[samples] = System.nanoTime();
		SAMPLE_CPU[samples] = cpuNanos;
		samples++;
		nextSampleAt = now + (samples < 3 ? 200_000_000L : 1_000_000_000L);
	}

	/** Writes the line for the long frame from {@code start} to {@code end}. */
	private static void report(long start, long end) {
		if (samples > 0 && sampledFrame == start && frameCap(SAMPLE_INFO[0].getStackTrace()) && frameCap(SAMPLE_INFO[samples - 1].getStackTrace())) {
			// held back on purpose by a frame-rate cap (a background or menu FPS limit, down to 1 FPS): long by design, not a freeze
			samples = 0;
			return;
		}
		total++;
		long nanos = end - start;
		long now = System.nanoTime();
		if (now - windowStart > WINDOW_NANOS) {
			windowStart = now;
			linesInWindow = 0;
		}
		boolean ours = samples > 0 && sampledFrame == start;
		if (linesInWindow >= MAX_LINES) {
			suppressed++;
			samples = 0;
			return;
		}
		linesInWindow++;
		long ms = nanos / 1_000_000L;
		StringBuilder line = new StringBuilder(640);
		line.append("Hitch: a ").append(ms).append(" ms frame (").append(context).append(')');
		if (suppressed > 0) {
			line.append(" [").append(suppressed).append(" more not written]");
			suppressed = 0;
		}

		// collections that overlapped the frame
		long fromMs = uptimeMs(start) - 5;
		long toMs = uptimeMs(end) + 5;
		long pauseMs = 0;
		long cycleMs = 0;
		boolean stallCause = false;
		long heapAfter = -1;
		long heapMax = -1;
		StringBuilder gcs = new StringBuilder();
		synchronized (GC_LOCK) {
			int n = Math.min(gcCount, GC_RING);
			for (int k = 0; k < n; k++) {
				int i = Math.floorMod(gcNext - 1 - k, GC_RING);
				long s = GC_START[i];
				long e = GC_END[i];
				if (e < fromMs || s > toMs) {
					continue;
				}
				long overlap = Math.max(0, Math.min(e, toMs) - Math.max(s, fromMs));
				if (GC_PAUSE[i]) {
					pauseMs += overlap;
				} else {
					cycleMs = Math.max(cycleMs, overlap);
				}
				String cause = GC_CAUSE[i];
				if (cause != null && cause.toLowerCase(Locale.ROOT).contains("stall")) {
					stallCause = true;
				}
				if (GC_HEAP_AFTER[i] > heapAfter) {
					heapAfter = GC_HEAP_AFTER[i];
					heapMax = GC_HEAP_MAX[i];
				}
				if (gcs.length() < 300) {
					gcs.append(gcs.length() == 0 ? "" : ", ").append(GC_NAME[i]).append(' ').append(e - s).append(" ms (").append(cause).append(')');
				}
			}
		}
		boolean heapFull = heapAfter > 0 && heapMax > 0 && heapAfter * 100 >= heapMax * 85;
		line.append(" | collections: ").append(gcs.length() == 0 ? "none" : gcs);
		if (heapAfter >= 0) {
			line.append(", heap after ").append(heapAfter >> 20).append(" of ").append(heapMax >> 20).append(" MB");
		}
		long heldMs = heldWithin(start, end);
		if (heldMs > 0) {
			line.append(" | whole game held ").append(heldMs).append(" ms");
		}

		// what the render thread was doing
		ThreadInfo first = ours ? SAMPLE_INFO[0] : null;
		ThreadInfo last = ours ? SAMPLE_INFO[samples - 1] : null;
		int busy = -1;
		if (ours && preFrame == start && preCpu >= 0 && SAMPLE_CPU[samples - 1] >= 0) {
			// the render thread's CPU from halfway to the threshold to its last look, against the wall time between them
			long wall = SAMPLE_AT[samples - 1] - preAt;
			if (wall > 0) {
				busy = (int) Math.max(0, Math.min(100, (SAMPLE_CPU[samples - 1] - preCpu) * 100 / wall));
			}
		}
		if (last != null) {
			line.append(" | render thread ").append(last.getThreadState());
			if (busy >= 0) {
				line.append(", ").append(busy).append("% CPU");
			}
			if (last.getLockName() != null) {
				line.append(", waiting for ").append(last.getLockName());
				if (last.getLockOwnerName() != null) {
					line.append(" held by \"").append(last.getLockOwnerName()).append('"');
				}
			}
			line.append(" at ");
			appendFrames(line, last.getStackTrace(), 8);
			if (first != null && first != last && !sameTop(first, last)) {
				line.append(" | earlier at ");
				appendFrames(line, first.getStackTrace(), 4);
			}
		} else {
			line.append(" | render thread: no look (the frame ended within one)");
		}

		// the verdict
		StackTraceElement[] stack = last != null ? last.getStackTrace() : new StackTraceElement[0];
		line.append(" | likely: ").append(verdict(ms, pauseMs, cycleMs, stallCause, heapFull, busy, heldMs, last != null,
			last != null ? last.getLockName() : null, last != null ? last.getLockOwnerName() : null, last != null ? last.getThreadState() : null, stack));
		samples = 0;
		FlintLog.LOGGER.warn(line.toString());
	}

	/** Milliseconds of {@code start}..{@code end} (nanos) during which the watcher found the whole game held. */
	private static long heldWithin(long start, long end) {
		long nanos = 0;
		for (int i = 0; i < HELD_RING; i++) {
			if (HELD_TO[i] != 0) {
				nanos += Math.max(0, Math.min(HELD_TO[i], end) - Math.max(HELD_FROM[i], start));
			}
		}
		return nanos / 1_000_000L;
	}

	/**
	 * The likely cause of a {@code ms} long frame: collection pauses ({@code pauseMs}) or cycles ({@code cycleMs}) that overlapped
	 * it, whether a collection's cause was an allocation stall, whether the heap was nearly full after it, the render thread's
	 * CPU share past the threshold ({@code busy}, -1 unknown), how long the whole game was held ({@code heldMs}), and the render
	 * thread's last look ({@code looked}: its lock, the lock's owner, its state and stack; null and empty without one).
	 */
	static String verdict(long ms, long pauseMs, long cycleMs, boolean stallCause, boolean heapFull, int busy, long heldMs, boolean looked,
		String lockName, String lockOwner, Thread.State state, StackTraceElement[] stack) {
		if (pauseMs * 2 >= ms) {
			return "garbage collection pause";
		}
		if (stallCause || (cycleMs * 2 >= ms && heapFull && busy >= 0 && busy < 50)) {
			return "garbage collector allocation stall (the heap was too full)";
		}
		if (heldMs * 2 >= ms) {
			return "the whole game was held " + heldMs + " ms" + (pauseMs > 0 ? " (collection pauses " + pauseMs + " ms of it)" : "")
				+ ": a JVM safepoint its threads were slow to reach, or the computer didn't run the game (busy, short of memory, or asleep)";
		}
		if (looked && lockName != null && state != Thread.State.RUNNABLE) {
			return "waiting for a lock" + (lockOwner != null ? " held by \"" + lockOwner + "\"" : "");
		}
		if (looked && busy >= 70) {
			return "busy on the render thread in " + topOwnFrame(stack);
		}
		if (looked && state == Thread.State.RUNNABLE && busy >= 0 && busy < 15 && (stack.length == 0 || !stack[0].isNativeMethod())) {
			// Ready to run Java code, yet it barely ran: Windows gave its CPU time to other programs (or the PC was paging).
			return "the computer didn't run the render thread (it was ready in " + topOwnFrame(stack) + " but got " + busy
				+ "% of a core): other programs busy, or short of memory";
		}
		if (stack.length > 0 && stack[0].isNativeMethod()) {
			return "waiting in native code (graphics driver, window or disk): " + stack[0].getMethodName() + " from " + topOwnFrame(stack);
		}
		if (looked) {
			return "waiting in " + topOwnFrame(stack);
		}
		if (pauseMs + cycleMs > 0) {
			return "unknown (no look; collection pauses were " + pauseMs + " ms of it)";
		}
		return "unknown (too short for a look)";
	}

	/**
	 * Whether a look finds the render thread waiting in a frame-rate cap itself: Minecraft's limiter (limitDisplayFPS, which
	 * background FPS limits such as Flint's or Dynamic FPS's drive) or LWJGL 2's Display.sync on 1.8.9. Only the top frames count,
	 * so code a window callback runs from inside the limiter's wait is still a freeze.
	 */
	static boolean frameCap(StackTraceElement[] stack) {
		for (int i = 0; i < Math.min(4, stack.length); i++) {
			String c = stack[i].getClassName();
			if ("limitDisplayFPS".equals(stack[i].getMethodName()) || c.endsWith(".FramerateLimiter") || "org.lwjgl.opengl.Sync".equals(c)) {
				return true;
			}
		}
		return false;
	}

	private static boolean sameTop(ThreadInfo a, ThreadInfo b) {
		StackTraceElement[] x = a.getStackTrace();
		StackTraceElement[] y = b.getStackTrace();
		return x.length > 0 && y.length > 0 && x[0].equals(y[0]);
	}

	private static void appendFrames(StringBuilder line, StackTraceElement[] stack, int max) {
		for (int i = 0; i < Math.min(max, stack.length); i++) {
			StackTraceElement e = stack[i];
			line.append(i == 0 ? "" : " < ").append(shortClass(e.getClassName())).append('.').append(e.getMethodName());
			if (e.getLineNumber() > 0) {
				line.append(':').append(e.getLineNumber());
			}
		}
	}

	/** The first frame outside the JDK and LWJGL: whose code the render thread was in. */
	static String topOwnFrame(StackTraceElement[] stack) {
		for (StackTraceElement e : stack) {
			String c = e.getClassName();
			if (!(c.startsWith("java.") || c.startsWith("jdk.") || c.startsWith("sun.") || c.startsWith("org.lwjgl."))) {
				return shortClass(c) + "." + e.getMethodName();
			}
		}
		return stack.length > 0 ? shortClass(stack[0].getClassName()) + "." + stack[0].getMethodName() : "?";
	}

	static String shortClass(String name) {
		int dot = name.lastIndexOf('.');
		int prev = dot > 0 ? name.lastIndexOf('.', dot - 1) : -1;
		return prev >= 0 ? name.substring(prev + 1) : name;
	}
}

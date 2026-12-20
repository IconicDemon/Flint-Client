package com.flintclient.qa;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;

/**
 * A high-rate gaming mouse (1000 to 8000 reports a second), simulated where the window system hands mouse movement to the game
 * (dev only). A background thread sends one movement per report at the exact report rate (a spin-timed schedule; a late thread
 * catches up at once, as a USB backlog does) through QaHiRateSender: on the GLFW lines a WM_MOUSEMOVE posted to the game's own
 * window (each one a message GLFW turns into a cursor callback, as a raw-input mouse's WM_INPUT is; never coalesced), on the SDL
 * lines (26.3 and newer) a mouse-motion event on SDL's queue, as SDL's raw-input thread queues one per report. The real pointer
 * never moves and the window stays behind: Minecraft is told its mouse is captured and its window active (no real grab), so the
 * movement turns the camera through Minecraft's own path (MouseHandler.onMove, then turnPlayer once a frame).
 *
 * <p>The hand moves at COUNTS_PER_S whatever the rate (8000 a second: one count a report at 8000 Hz, eight at 1000 Hz), left
 * and right in 1000-count sweeps. Each frame's start records the counts sent so far and the camera's yaw, so {@code stop} says
 * whether the camera followed: every count turned (none dropped), and each frame turned by what came in for it (no frame
 * left still while counts came in, none turning twice as far: no bunching).
 *
 * <p>{@code call com.flintclient.qa.QaHiRate.start HZ COUNTS_PER_S}, a {@code frames} step, then
 * {@code call com.flintclient.qa.QaHiRate.stop NAME} (one "hirate" line and hirate-NAME.csv in the run folder).
 */
public final class QaHiRate {
	private static final int MAX = 200_000;
	/** Counts before the hand turns back: the window-sized sweep. */
	static final int SPAN = 1000;
	private static final long[] T = new long[MAX];
	private static final long[] SENT = new long[MAX];
	private static final float[] YAW = new float[MAX];
	private static final int[] RECEIVED = new int[MAX];
	private static int frames;
	private static volatile boolean running;
	/** Written by the sender thread only. */
	private static volatile long sentCounts;
	private static volatile long sentEvents;
	private static volatile long failed;
	private static volatile long maxBehindNs;
	private static volatile int received;
	private static long t0;
	private static int hz;
	private static int perEvent;
	private static Thread sender;
	private static boolean grabbedBefore;
	private static Object activeBefore;

	private QaHiRate() {
	}

	/** Whether a run is on (MinecraftMixin keeps the window active meanwhile). */
	public static boolean running() {
		return running;
	}

	public static String start(int rate, int countsPerSecond) throws Exception {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) {
			return "hirate: no player";
		}
		hz = rate;
		perEvent = Math.max(1, countsPerSecond / rate);
		String how = QaHiRateSender.prepare(mc);
		Field grabbed = QaNames.field(MouseHandler.class, "mouseGrabbed");
		grabbedBefore = grabbed.getBoolean(mc.mouseHandler);
		activeBefore = active(mc, null);
		// Where the sweep starts, so the first movement isn't a jump from wherever the pointer last was.
		QaNames.field(MouseHandler.class, "xpos").setDouble(mc.mouseHandler, QaHiRateSender.X0);
		QaNames.field(MouseHandler.class, "ypos").setDouble(mc.mouseHandler, QaHiRateSender.Y0);
		grabbed.setBoolean(mc.mouseHandler, true);
		active(mc, Boolean.TRUE);
		frames = 0;
		received = 0;
		sentCounts = 0;
		sentEvents = 0;
		failed = 0;
		maxBehindNs = 0;
		t0 = System.nanoTime();
		running = true;
		long period = 1_000_000_000L / rate;
		sender = new Thread(() -> {
			long next = System.nanoTime();
			int dir = 1;
			int pos = 0;
			while (running) {
				long now = System.nanoTime();
				if (now < next) {
					Thread.onSpinWait();
					continue;
				}
				if (now - next > maxBehindNs) {
					maxBehindNs = now - next;
				}
				next += period;
				int dx = dir * perEvent;
				if (pos + dx > SPAN || pos + dx < 0) {
					dir = -dir;
					dx = -dx;
				}
				pos += dx;
				// Counted before it is sent: a frame that starts right after the send already has it.
				sentCounts += dx;
				if (QaHiRateSender.send(dx, pos)) {
					sentEvents++;
				} else {
					sentCounts -= dx;
					pos -= dx;
					failed++;
				}
			}
		}, "QA high-rate mouse");
		sender.setDaemon(true);
		sender.setPriority(Thread.MAX_PRIORITY);
		sender.start();
		return String.format(Locale.ROOT, "hirate start %d Hz, %d counts a report (%d counts/s) via %s", rate, perEvent, perEvent * rate, how);
	}

	/** QaFrames.frame (the head of runTick): the counts sent so far and the camera's yaw as this frame starts. */
	static void frame(Minecraft mc) {
		if (!running || mc.player == null || frames >= MAX) {
			return;
		}
		T[frames] = System.nanoTime() - t0;
		SENT[frames] = sentCounts;
		YAW[frames] = mc.player.getYRot();
		RECEIVED[frames] = received;
		frames++;
	}

	/** MouseHandler.onMove (head): a movement reached the game. */
	public static void moved() {
		if (running) {
			received++;
		}
	}

	public static String stop(String name) throws Exception {
		Minecraft mc = Minecraft.getInstance();
		running = false;
		if (sender != null) {
			sender.join(2000);
		}
		QaNames.field(MouseHandler.class, "mouseGrabbed").setBoolean(mc.mouseHandler, grabbedBefore);
		active(mc, activeBefore);
		QaHiRateSender.done();
		double sens = mc.options.sensitivity().get();
		double f = sens * 0.6F + 0.2F;
		// Minecraft's turn: counts x f^3 x 8, then 0.15 degrees each (Entity.turn).
		double degPerCount = f * f * f * 8.0 * 0.15;
		int n = frames;
		return analyse(name, n, degPerCount, mc);
	}

	private static String analyse(String name, int n, double degPerCount, Minecraft mc) throws Exception {
		if (n < 20) {
			return "hirate " + name + " too few frames (" + n + ")";
		}
		// Frame i turns the camera between YAW[i] and YAW[i+1]; the counts that came in for it are the ones sent between the
		// last frame's start and this one's (lag 0) or a frame earlier (lag 1: a line that reads its input at the end of a
		// frame). The lag that fits best is the line's; the first 5 frames are skipped (the sweep starting).
		int first = 5;
		int last = n - 3;
		double[] turned = new double[n];
		for (int i = first; i <= last; i++) {
			turned[i] = (YAW[i + 1] - YAW[i]) / degPerCount;
		}
		int bestLag = 0;
		double bestErr = Double.MAX_VALUE;
		for (int lag = 0; lag <= 2; lag++) {
			double err = 0;
			for (int i = first; i <= last; i++) {
				err += Math.abs(turned[i] - sentFor(i, lag));
			}
			if (err < bestErr) {
				bestErr = err;
				bestLag = lag;
			}
		}
		double sumSent = 0;
		double sumTurned = 0;
		double sumAbsSent = 0;
		int still = 0;
		int bunched = 0;
		int moving = 0;
		double[] errs = new double[last - first + 1];
		StringBuilder csv = new StringBuilder("t_ms,frame_ms,sent_counts,turned_counts\n");
		for (int i = first; i <= last; i++) {
			double s = sentFor(i, bestLag);
			double t = turned[i];
			sumSent += Math.abs(s);
			sumTurned += Math.abs(t);
			sumAbsSent += Math.abs(s);
			errs[i - first] = Math.abs(t - s);
			if (Math.abs(s) >= 2) {
				moving++;
				if (Math.abs(t) < 0.5) {
					still++;
				} else if (Math.abs(t) > 2 * Math.abs(s) + 2) {
					bunched++;
				}
			}
			csv.append(String.format(Locale.ROOT, "%.3f,%.4f,%.1f,%.3f%n", T[i] / 1e6, (T[i + 1] - T[i]) / 1e6, s, t));
		}
		Files.writeString(Path.of(System.getProperty("flintqa.out", ".")).resolve("hirate-" + name + ".csv"), csv, StandardCharsets.UTF_8);
		Arrays.sort(errs);
		int m = errs.length;
		double meanAbsSent = sumAbsSent / m;
		// Every count sent over the whole run against the whole turn (the last frame's yaw against the first's).
		double totalSent = SENT[n - 1] - SENT[first];
		double totalTurned = (YAW[n - 1] - YAW[first]) / degPerCount;
		double seconds = (T[n - 1] - T[0]) / 1e9;
		return String.format(Locale.ROOT,
			"hirate %s hz=%d perReport=%d reports=%d failed=%d received=%d (%.4f of sent) frames=%d fps=%.1f lag=%d turnedVsSent=%.5f "
				+ "|net| sent=%.1f turned=%.1f perFrameErr mean=%.2f p99=%.2f max=%.2f counts (of %.1f a frame) still=%d bunched=%d of %d moving "
				+ "senderMaxBehind=%.2fms degPerCount=%.5f fpsCap=%s",
			name, hz, perEvent, sentEvents, failed, received, sentEvents == 0 ? 0 : received / (double) sentEvents, n, n / seconds, bestLag,
			sumSent == 0 ? 0 : sumTurned / sumSent, totalSent, totalTurned, Arrays.stream(errs).average().orElse(0), errs[Math.min(m - 1, (int) (m * 0.99))],
			errs[m - 1], meanAbsSent, still, bunched, moving, maxBehindNs / 1e6, degPerCount, mc.options.framerateLimit().get());
	}

	/** The counts sent for frame i at this lag: between the start of frame i - lag - 1 and frame i - lag. */
	private static double sentFor(int i, int lag) {
		int a = i - lag;
		return a < 1 ? 0 : SENT[a] - SENT[a - 1];
	}

	/**
	 * Whether Minecraft counts its window as active (1.21.x and older: Minecraft.windowActive; 26.x: Window.focused), and with
	 * {@code set} non-null, setting it. Returns what it was.
	 */
	private static Object active(Minecraft mc, Object set) throws Exception {
		Field f;
		Object owner;
		try {
			f = QaNames.field(Minecraft.class, "windowActive");
			owner = mc;
		} catch (NoSuchFieldException e) {
			f = mc.getWindow().getClass().getDeclaredField("focused");
			f.setAccessible(true);
			owner = mc.getWindow();
		}
		Object was = f.get(owner);
		if (set != null) {
			f.set(owner, set);
		}
		return was;
	}
}

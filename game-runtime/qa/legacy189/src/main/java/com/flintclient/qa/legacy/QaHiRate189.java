package com.flintclient.qa.legacy;

import com.sun.jna.Function;
import com.sun.jna.Pointer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.client.Minecraft;

/**
 * The modern QA mod's QaHiRate on 1.8.9 (LWJGL 2, dev only): a high-rate gaming mouse (1000 to 8000 reports a second) as
 * WM_MOUSEMOVE messages posted to the game's own window from a spin-timed thread, so each goes through Windows' message queue,
 * LWJGL 2's window procedure and Mouse.poll, and turns the camera through Minecraft's own Mouse.tick (the hidden window counts as
 * active and the game as focused meanwhile; no real grab). LWJGL 2 reads WM_MOUSEMOVE, which Windows coalesces for a real mouse
 * (one waiting move, at the newest position): mode {@code coalesced} posts a move only once the game took the last one (newest
 * position), {@code flood} posts one per report (the worst case, as raw input would deliver). Each frame's start records the
 * counts sent so far and the yaw; {@code stop} says whether every count turned the camera and each frame turned by what came in
 * for it.
 *
 * <p>{@code call com.flintclient.qa.legacy.QaHiRate189.start HZ COUNTS_PER_S MODE}, a {@code frames} step,
 * {@code call com.flintclient.qa.legacy.QaHiRate189.stop NAME}.
 */
public final class QaHiRate189 {
	private static final int MAX = 200_000;
	private static final int SPAN = 1000;
	private static final int X0 = 100;
	private static final int Y0 = 300;
	private static final int WM_MOUSEMOVE = 0x0200;
	private static final long[] T = new long[MAX];
	private static final long[] SENT = new long[MAX];
	private static final float[] YAW = new float[MAX];
	private static int frames;
	private static volatile boolean running;
	private static volatile long sentCounts;
	private static volatile long reports;
	private static volatile long posts;
	private static volatile long failed;
	private static volatile long pumps;
	private static volatile long maxBehindNs;
	private static long t0;
	private static int hz;
	private static int perEvent;
	private static boolean flood;
	private static Thread sender;
	private static boolean focusedBefore;

	private QaHiRate189() {
	}

	public static boolean running() {
		return running;
	}

	/** The process and render-thread CPU time so far (as the modern QA's "cpu" step): two around a recording give its CPU use. */
	public static String cpu(String name) {
		com.sun.management.OperatingSystemMXBean os = (com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean();
		return "cpu " + name + " uptimeMs=" + java.lang.management.ManagementFactory.getRuntimeMXBean().getUptime() + " cpuMs="
			+ os.getProcessCpuTime() / 1000000 + " threadCpuMs=" + java.lang.management.ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime() / 1000000;
	}

	/** VSync on or off (Minecraft's option and the window's swap interval). */
	public static String vsync(boolean on) {
		Minecraft mc = Minecraft.getInstance();
		mc.options.vsync = on;
		org.lwjgl.opengl.Display.setVSyncEnabled(on);
		return "vsync " + on;
	}

	/** Visual Polish's Even frame pacing switch, as the menu sets it (an A/B of the frame cap's wait in one session). */
	public static String pacing(boolean on) {
		com.flintclient.legacy.mods.VisualPolish polish = com.flintclient.legacy.Flint.modules().visualPolish;
		polish.pacing.set(on);
		return "even frame pacing " + on + " -> paced " + polish.evenPacing();
	}

	public static String start(int rate, int countsPerSecond, String mode) throws Exception {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) {
			return "hirate: no player";
		}
		Object h = Class.forName("com.flintclient.legacy.swap.SwapWindow189").getMethod("hwnd").invoke(null);
		if (h == null) {
			return "hirate: no window handle";
		}
		Pointer hwnd = (Pointer) h;
		Function post = Function.getFunction("user32", "PostMessageW");
		hz = rate;
		perEvent = Math.max(1, countsPerSecond / rate);
		flood = "flood".equals(mode);
		focusedBefore = mc.focused;
		mc.focused = true;
		frames = 0;
		sentCounts = 0;
		reports = 0;
		posts = 0;
		failed = 0;
		maxBehindNs = 0;
		// The sweep's start, so the first poll doesn't see a jump from wherever the pointer was.
		post.invokeInt(new Object[] {hwnd, WM_MOUSEMOVE, 0L, ((long) Y0 << 16) | X0});
		t0 = System.nanoTime();
		running = true;
		long period = 1_000_000_000L / rate;
		sender = new Thread(() -> {
			long next = System.nanoTime();
			int dir = 1;
			int pos = 0;
			long postedAtPump = -1;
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
				sentCounts += dx;
				reports++;
				// Coalesced: a move waits in the queue until the game's next message pump; newer reports only move its position.
				if (!flood && postedAtPump == pumps) {
					continue;
				}
				if (post.invokeInt(new Object[] {hwnd, WM_MOUSEMOVE, 0L, ((long) Y0 << 16) | (X0 + pos)}) != 0) {
					posts++;
					postedAtPump = pumps;
				} else {
					failed++;
				}
			}
		}, "QA high-rate mouse");
		sender.setDaemon(true);
		sender.setPriority(Thread.MAX_PRIORITY);
		sender.start();
		return String.format(Locale.ROOT, "hirate start %d Hz, %d counts a report (%d counts/s), %s WM_MOUSEMOVE posted to the game window", rate, perEvent,
			perEvent * rate, flood ? "every report a" : "coalesced");
	}

	/** GameRendererMixin (the head of render): the counts sent so far and the camera's yaw as this frame starts. */
	public static void frame(Minecraft mc) {
		if (!running || mc.player == null || frames >= MAX) {
			return;
		}
		T[frames] = System.nanoTime() - t0;
		SENT[frames] = sentCounts;
		YAW[frames] = mc.player.yaw;
		frames++;
	}

	/** UpdateDisplayMixin (after Display.update): the window's messages were taken. */
	public static void pumped() {
		pumps++;
	}

	public static String stop(String name) throws Exception {
		Minecraft mc = Minecraft.getInstance();
		running = false;
		if (sender != null) {
			sender.join(2000);
		}
		mc.focused = focusedBefore;
		float sens = mc.options.mouseSensitivity;
		float f = sens * 0.6F + 0.2F;
		double degPerCount = f * f * f * 8.0F * 0.15;
		int n = frames;
		if (n < 20) {
			return "hirate " + name + " too few frames (" + n + ")";
		}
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
		Files.write(Path.of(System.getProperty("flintqa.out", ".")).resolve("hirate-" + name + ".csv"), csv.toString().getBytes(StandardCharsets.UTF_8));
		Arrays.sort(errs);
		int m = errs.length;
		double totalSent = SENT[n - 1] - SENT[first];
		double totalTurned = (YAW[n - 1] - YAW[first]) / degPerCount;
		double seconds = (T[n - 1] - T[0]) / 1e9;
		return String.format(Locale.ROOT,
			"hirate %s hz=%d perReport=%d mode=%s reports=%d posts=%d failed=%d frames=%d fps=%.1f lag=%d turnedVsSent=%.5f |net| sent=%.1f turned=%.1f "
				+ "perFrameErr mean=%.2f p99=%.2f max=%.2f counts (of %.1f a frame) still=%d bunched=%d of %d moving senderMaxBehind=%.2fms degPerCount=%.5f fpsCap=%d",
			name, hz, perEvent, flood ? "flood" : "coalesced", reports, posts, failed, n, n / seconds, bestLag, sumSent == 0 ? 0 : sumTurned / sumSent,
			totalSent, totalTurned, Arrays.stream(errs).average().orElse(0), errs[Math.min(m - 1, (int) (m * 0.99))], errs[m - 1], sumSent / m, still, bunched,
			moving, maxBehindNs / 1e6, degPerCount, mc.options.fpsLimit);
	}

	private static double sentFor(int i, int lag) {
		int a = i - lag;
		return a < 1 ? 0 : SENT[a] - SENT[a - 1];
	}
}

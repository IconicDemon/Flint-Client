package com.flintclient.qa.legacy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Black-line watch on 1.8.9 (dev only; the modern QaPresentWatch's copy, the pixels read by QaPresentGl189): every frame as it is handed to the window, what the player would see at its edges. The hidden
 * QA desktop isn't composited, so the window's picture can't be captured from outside; this looks from inside, at present time:
 * <ul>
 * <li>the window's client area as Windows has it (GetClientRect) against the surface the frame goes to (the swapchain on 26.x,
 * the GL drawable before), the main render target and Minecraft's own window size: a surface smaller than the client area
 * leaves part of the window uncovered (black);</li>
 * <li>on the GL lines, the frame's own pixels read back just before the swap: fully black lines at each of the 4 edges, and
 * full-height or full-width black strips inside (7 rows and 7 columns sampled);</li>
 * <li>how long the window stays uncovered after each window change (QaWinDrive tells it when it changes the window) and the
 * longest gap between two frames.</li>
 * </ul>
 * {@code call com.flintclient.qa.legacy.QaPresentWatch189.start NAME}, {@code ...phase LABEL}, {@code ...report NAME} (a summary in the log
 * and present-NAME.txt with every flagged frame).
 */
public final class QaPresentWatch189 {
	private static final int MAX_LINES = 3000;
	private static volatile boolean active;
	private static volatile String phase = "-";
	private static String name = "-";
	private static long hwnd;
	private static int frames;
	private static int bad;
	private static int stale;
	private static long runStart;
	private static int runFrames;
	private static String runWhat = "";
	private static long longestRun;
	private static int longestRunFrames;
	private static String longestRunWhat = "none";
	private static int worstPx;
	private static String worstFrame = "none";
	private static int dumps;
	private static long lastPresent;
	private static long maxGap;
	private static String maxGapWhat = "none";
	private static volatile long pendingSince;
	private static long maxUncovered;
	private static String maxUncoveredWhat = "none";
	private static final List<Long> uncovered = new ArrayList<>();
	private static final List<String> lines = new ArrayList<>();
	private static final java.util.Set<String> savedPhases = new java.util.HashSet<>();

	private QaPresentWatch189() {
	}

	public static boolean active() {
		return active;
	}

	public static synchronized String start(String watchName) {
		name = watchName;
		hwnd = Win189.hwnd();
		frames = 0;
		bad = 0;
		stale = 0;
		runStart = 0;
		runFrames = 0;
		longestRun = 0;
		longestRunFrames = 0;
		longestRunWhat = "none";
		worstPx = 0;
		worstFrame = "none";
		dumps = 0;
		lastPresent = 0;
		maxGap = 0;
		maxGapWhat = "none";
		pendingSince = 0;
		maxUncovered = 0;
		maxUncoveredWhat = "none";
		uncovered.clear();
		lines.clear();
		savedPhases.clear();
		phase = "start";
		active = true;
		lastDpi = dpi();
		return "present watch " + watchName + " hwnd " + Long.toHexString(hwnd) + " " + lastDpi;
	}

	public static String phase(String label) {
		phase = label;
		return "phase " + label;
	}

	static String phaseNow() {
		return phase;
	}

	/** More about this frame for its line (the GL hook: the GUI scale and size Minecraft draws the GUI at). */
	public static volatile String note = "";
	private static java.lang.reflect.Method ratio;
	private static boolean ratioLooked;

	/** Flint's window pixels per GUI unit (Frame.windowGuiRatio), or "-" without Flint. */
	public static String flintRatio() {
		if (!ratioLooked) {
			ratioLooked = true;
			try {
				ratio = Class.forName("com.flintclient.client.platform.Frame").getMethod("windowGuiRatio");
			} catch (ReflectiveOperationException | LinkageError e) {
				ratio = null;
			}
		}
		try {
			return ratio == null ? "-" : String.valueOf(ratio.invoke(null));
		} catch (ReflectiveOperationException | RuntimeException e) {
			return "?";
		}
	}

	/** QaWinDrive changed the window just now: from here until a frame covers the new client area, it counts as uncovered. */
	static void changed() {
		if (pendingSince == 0) {
			pendingSince = System.nanoTime();
		}
	}

	/**
	 * One frame, just before it goes to the window (render thread). sW × sH: the surface (swapchain or GL drawable); tW × tH: the
	 * main render target; fbW × fbH: Minecraft's window size; dark: the fully black lines at the top, bottom, left and right edge
	 * (null where the pixels can't be read); strips: full-length black lines inside (-1: not read). True when this frame is the
	 * worst black frame so far and should be saved (the GL hook then writes it).
	 */
	public static synchronized boolean frame(int sW, int sH, int tW, int tH, int fbW, int fbH, int[] dark, int strips) {
		if (!active) {
			return false;
		}
		long now = System.nanoTime();
		frames++;
		if (frames % 30 == 1) {
			String d = dpi();
			if (!d.equals(lastDpi)) {
				lines.add("DPI CHANGED at frame " + frames + " in " + phase + ": " + lastDpi + " -> " + d);
				lastDpi = d;
			}
		}
		if (lastPresent != 0 && now - lastPresent > maxGap) {
			maxGap = now - lastPresent;
			maxGapWhat = phase;
		}
		lastPresent = now;
		int[] client = Win189.client(hwnd);
		if (client == null) {
			hwnd = Win189.hwnd();
			client = Win189.client(hwnd);
		}
		if (client == null || client[0] <= 0 || client[1] <= 0) {
			return false; // minimised, or no Win32 window
		}
		int cW = client[0];
		int cH = client[1];
		int shortW = sW > 0 ? cW - sW : 0;
		int shortH = sH > 0 ? cH - sH : 0;
		int darkMax = 0;
		if (dark != null) {
			for (int d : dark) {
				darkMax = Math.max(darkMax, d);
			}
		}
		boolean surfaceShort = shortW > 0 || shortH > 0;
		boolean black = darkMax > 0 || strips > 0;
		boolean sizeLag = tW != cW || tH != cH || fbW != cW || fbH != cH;
		String what = String.format(Locale.ROOT, "%s client %dx%d surface %dx%d target %dx%d window %dx%d", phase, cW, cH, sW, sH, tW, tH,
			fbW, fbH);
		what += note;
		if (dark != null) {
			what += String.format(Locale.ROOT, " black edge lines top %d bottom %d left %d right %d strips %d", dark[0], dark[1], dark[2], dark[3],
				strips);
		}
		boolean isBad = surfaceShort || black;
		boolean save = false;
		if (isBad) {
			bad++;
			int px = Math.max(Math.max(shortW, shortH), darkMax) + Math.max(0, strips);
			if (px > worstPx) {
				worstPx = px;
				worstFrame = what;
			}
			// The first black frame of each phase is kept (the GL hook writes it), up to 14.
			save = dark != null && dumps < 14 && savedPhases.add(phase);
			if (save) {
				dumps++;
			}
			if (runFrames == 0) {
				runStart = now;
				runWhat = phase;
			}
			runFrames++;
		} else if (runFrames > 0) {
			endRun(now);
		}
		if (sizeLag) {
			stale++;
		}
		if (pendingSince != 0 && !isBad && !sizeLag) {
			long u = now - pendingSince;
			uncovered.add(u);
			if (u > maxUncovered) {
				maxUncovered = u;
				maxUncoveredWhat = phase;
			}
			pendingSince = 0;
		}
		if ((isBad || sizeLag) && lines.size() < MAX_LINES) {
			lines.add(String.format(Locale.ROOT, "%.1f ms #%d %s%s%s", (now - runStartOr(now)) / 1e6, frames, isBad ? "BAD " : "LAG ", what,
				save ? " (saved as present-" + name + "-" + dumps + ".bmp)" : ""));
		}
		return save;
	}

	private static long runStartOr(long now) {
		return runFrames > 0 ? runStart : now;
	}

	private static void endRun(long now) {
		long length = now - runStart;
		if (length > longestRun) {
			longestRun = length;
			longestRunFrames = runFrames;
			longestRunWhat = runWhat;
		}
		runFrames = 0;
	}

	/** A kept frame's file name for the GL hook (present-NAME-N.bmp in the QA output folder). */
	public static Path dumpPath() {
		return Path.of(System.getProperty("flintqa.out", ".")).resolve("present-" + name + "-" + dumps + ".bmp");
	}

	/** A 32-bit BMP (BGRA rows bottom up, as GL reads them), by hand: no java.awt, no ImageIO. */
	public static void writeBmp(Path path, int w, int h, byte[] bgra) {
		java.nio.ByteBuffer head = java.nio.ByteBuffer.allocate(54).order(java.nio.ByteOrder.LITTLE_ENDIAN);
		head.put((byte) 'B').put((byte) 'M').putInt(54 + bgra.length).putInt(0).putInt(54);
		head.putInt(40).putInt(w).putInt(h).putShort((short) 1).putShort((short) 32).putInt(0).putInt(bgra.length).putInt(2835).putInt(2835)
			.putInt(0).putInt(0);
		try (java.io.OutputStream out = Files.newOutputStream(path)) {
			out.write(head.array());
			out.write(bgra);
		} catch (IOException e) {
			// the frame's line still has its numbers
		}
	}

	/**
	 * How Windows scales this process now: the calling thread's DPI awareness, the game window's own, and the window's DPI
	 * (GetThreadDpiAwarenessContext, GetWindowDpiAwarenessContext, GetAwarenessFromDpiAwarenessContext: 0 unaware, 1 system,
	 * 2 per monitor; GetDpiForWindow). A change after the window exists is how a window ends up drawn at 1/1.25.
	 */
	public static String dpi() {
		try {
			com.sun.jna.Function awareness = com.sun.jna.Function.getFunction("user32", "GetAwarenessFromDpiAwarenessContext");
			com.sun.jna.Pointer threadCtx = com.sun.jna.Function.getFunction("user32", "GetThreadDpiAwarenessContext").invokePointer(new Object[0]);
			int thread = awareness.invokeInt(new Object[] {threadCtx});
			String window = "-";
			String windowDpi = "-";
			if (hwnd != 0) {
				com.sun.jna.Pointer h = new com.sun.jna.Pointer(hwnd);
				com.sun.jna.Pointer windowCtx = com.sun.jna.Function.getFunction("user32", "GetWindowDpiAwarenessContext").invokePointer(new Object[] {h});
				window = String.valueOf(awareness.invokeInt(new Object[] {windowCtx}));
				windowDpi = String.valueOf(com.sun.jna.Function.getFunction("user32", "GetDpiForWindow").invokeInt(new Object[] {h}));
			}
			int system = com.sun.jna.Function.getFunction("user32", "GetDpiForSystem").invokeInt(new Object[0]);
			return "dpi awareness thread " + thread + " window " + window + ", dpi window " + windowDpi + " system " + system
				+ ", awt loaded " + awtLoaded();
		} catch (RuntimeException | LinkageError e) {
			return "dpi ? (" + e + ")";
		}
	}

	/** Whether any java.awt class that sets up the display (Toolkit, the graphics environment) is loaded in this JVM. */
	static String awtLoaded() {
		StringBuilder sb = new StringBuilder();
		for (String c : new String[] {"sun.awt.windows.WToolkit", "sun.awt.Win32GraphicsEnvironment", "java.awt.image.BufferedImage",
			"javax.imageio.ImageIO", "java.awt.Graphics2D"}) {
			try {
				java.lang.reflect.Method m = ClassLoader.class.getDeclaredMethod("findLoadedClass", String.class);
				m.setAccessible(true);
				if (m.invoke(ClassLoader.getSystemClassLoader(), c) != null || m.invoke(ClassLoader.getPlatformClassLoader(), c) != null) {
					sb.append(sb.length() == 0 ? "" : "+").append(c.substring(c.lastIndexOf('.') + 1));
				}
			} catch (ReflectiveOperationException | RuntimeException e) {
				return "?";
			}
		}
		return sb.length() == 0 ? "none" : sb.toString();
	}

	private static String lastDpi = "";

	/** For the tour: {@code call com.flintclient.qa.legacy.QaPresentWatch189.dpiNow} logs the DPI state now. */
	public static String dpiNow() {
		if (hwnd == 0) {
			hwnd = Win189.hwnd();
		}
		return dpi();
	}

	public static synchronized String report(String watchName) throws IOException {
		if (runFrames > 0) {
			endRun(System.nanoTime());
		}
		active = false;
		List<Long> sorted = new ArrayList<>(uncovered);
		sorted.sort(null);
		long p95 = sorted.isEmpty() ? 0 : sorted.get(Math.min(sorted.size() - 1, (int) Math.floor(sorted.size() * 0.95)));
		String summary = String.format(Locale.ROOT,
			"PRESENT %s frames %d bad %d (black or uncovered) size-lag %d | worst %d px: %s | longest bad run %.1f ms %d frames in %s"
				+ " | uncovered after a change: %d changes, p95 %.1f ms, max %.1f ms in %s | longest gap between frames %.1f ms in %s",
			watchName, frames, bad, stale, worstPx, worstFrame, longestRun / 1e6, longestRunFrames, longestRunWhat, sorted.size(), p95 / 1e6,
			maxUncovered / 1e6, maxUncoveredWhat, maxGap / 1e6, maxGapWhat) + " | " + lastDpi;
		List<String> out = new ArrayList<>();
		out.add(summary);
		out.addAll(lines);
		Files.write(Path.of(System.getProperty("flintqa.out", ".")).resolve("present-" + watchName + ".txt"), out, StandardCharsets.UTF_8);
		return summary;
	}
}

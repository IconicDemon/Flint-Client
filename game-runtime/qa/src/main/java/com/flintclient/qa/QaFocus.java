package com.flintclient.qa;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import net.minecraft.client.Minecraft;

/**
 * Focus checks (dev only): every frame's wall-clock time, whether Minecraft counts its window as active and its mouse as
 * captured, so an outside driver's focus switch times line up with when the game noticed and drew again. It never lifts the
 * no-grab switch (a QA game must never take the PC's cursor) and never brings a window forward.
 * <ul>
 * <li>{@code call com.flintclient.qa.QaFocus.track NAME} starts the per-frame record, {@code ...dump NAME} writes focus-NAME.csv;</li>
 * <li>{@code ...ready NAME} tells the driver (ready-NAME in the run folder) that the game is set up.</li>
 * </ul>
 */
public final class QaFocus {
	private static final int MAX = 100_000;
	private static final double[] AT = new double[MAX];
	private static final byte[] STATE = new byte[MAX];
	private static int frames;
	private static boolean tracking;
	private static long startNano;
	private static long startEpochMs;

	private QaFocus() {
	}

	public static String track(String name) {
		frames = 0;
		startEpochMs = System.currentTimeMillis();
		startNano = System.nanoTime();
		tracking = true;
		return "focus track " + name;
	}

	/** Now on the frame record's clock (epoch ms; QaFocusSim stamps its messages with it). */
	static double now() {
		return startEpochMs + (System.nanoTime() - startNano) / 1e6;
	}

	/** QaFrames.frame: one frame's time and state. */
	static void frame(Minecraft mc) {
		if (!tracking || frames >= MAX) {
			return;
		}
		AT[frames] = now();
		STATE[frames] = (byte) ((mc.isWindowActive() ? 1 : 0) | (mc.mouseHandler.isMouseGrabbed() ? 2 : 0) | (mc.options.fullscreen().get() ? 4 : 0));
		frames++;
	}

	public static String dump(String name) throws Exception {
		tracking = false;
		StringBuilder csv = new StringBuilder("epoch_ms,active,grabbed,fullscreen\n");
		for (int i = 0; i < frames; i++) {
			csv.append(String.format(Locale.ROOT, "%.3f,%d,%d,%d%n", AT[i], STATE[i] & 1, (STATE[i] >> 1) & 1, (STATE[i] >> 2) & 1));
		}
		Files.writeString(out().resolve("focus-" + name + ".csv"), csv, StandardCharsets.UTF_8);
		return "focus dump " + name + " frames=" + frames;
	}

	public static String ready(String name) throws Exception {
		Minecraft mc = Minecraft.getInstance();
		String state = "active=" + mc.isWindowActive() + " grabbed=" + mc.mouseHandler.isMouseGrabbed() + " fullscreen=" + mc.options.fullscreen().get();
		Files.writeString(out().resolve("ready-" + name), System.currentTimeMillis() + " " + state + "\n", StandardCharsets.UTF_8);
		return "focus ready " + name + " " + state;
	}

	private static Path out() {
		return Path.of(System.getProperty("flintqa.out", "."));
	}
}

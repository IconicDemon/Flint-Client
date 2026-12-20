package com.flintclient.qa.legacy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.Display;

/**
 * The modern QA mod's QaFocus on 1.8.9 (LWJGL 2, dev only): focus checks. Every frame's wall-clock time, whether LWJGL
 * counts the window as active, whether the mouse is captured and whether the game has its in-game focus, for focus-NAME.csv;
 * {@code ready NAME} tells an outside driver the game is set up. It never lifts the no-grab switch (a QA game must never take
 * the PC's cursor) and never brings a window forward.
 */
public final class QaFocus189 {
	private static final int MAX = 100_000;
	private static final double[] AT = new double[MAX];
	private static final byte[] STATE = new byte[MAX];
	private static int frames;
	private static boolean tracking;
	private static long startNano;
	private static long startEpochMs;

	private QaFocus189() {
	}

	public static String track(String name) {
		frames = 0;
		startEpochMs = System.currentTimeMillis();
		startNano = System.nanoTime();
		tracking = true;
		return "focus track " + name;
	}

	/** GameRendererMixin (the head of render): one frame's time and state. */
	public static void frame(Minecraft mc) {
		if (!tracking || frames >= MAX) {
			return;
		}
		AT[frames] = startEpochMs + (System.nanoTime() - startNano) / 1e6;
		STATE[frames] = (byte) ((Display.isActive() ? 1 : 0) | (Mouse.isGrabbed() ? 2 : 0) | (mc.options.fullscreen ? 4 : 0) | (mc.focused ? 8 : 0));
		frames++;
	}

	public static String dump(String name) throws Exception {
		tracking = false;
		StringBuilder csv = new StringBuilder("epoch_ms,active,grabbed,fullscreen,ingame_focus\n");
		for (int i = 0; i < frames; i++) {
			csv.append(String.format(Locale.ROOT, "%.3f,%d,%d,%d,%d%n", AT[i], STATE[i] & 1, (STATE[i] >> 1) & 1, (STATE[i] >> 2) & 1, (STATE[i] >> 3) & 1));
		}
		Files.write(out().resolve("focus-" + name + ".csv"), csv.toString().getBytes(StandardCharsets.UTF_8));
		return "focus dump " + name + " frames=" + frames;
	}

	public static String ready(String name) throws Exception {
		Minecraft mc = Minecraft.getInstance();
		String state = "active=" + Display.isActive() + " grabbed=" + Mouse.isGrabbed() + " ingame=" + mc.focused + " fullscreen=" + mc.options.fullscreen;
		Files.write(out().resolve("ready-" + name), (System.currentTimeMillis() + " " + state + "\n").getBytes(StandardCharsets.UTF_8));
		return "focus ready " + name + " " + state;
	}

	private static Path out() {
		return Path.of(System.getProperty("flintqa.out", "."));
	}
}

package com.flintclient.qa.legacy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.resource.Identifier;

/**
 * Minecraft 1.8.9's cape switching frame by frame, as the modern QA mod's QaCapeSwitch: {@code call
 * com.flintclient.qa.legacy.QaCapeSwitch.begin}, then a switch (Equip in the Cosmetics window, say), then {@code call
 * com.flintclient.qa.legacy.QaCapeSwitch.end NAME}. Every rendered frame (from LegacyFrames) it reads the cape the QA player's
 * cape layer binds (Flint's Store cape through ClientPlayerEntityMixin, else Minecraft's, else none), and {@code end} writes
 * {@code cape-switch-NAME.csv} (one row per change: when, which texture) and answers how many times it changed. Dev only.
 */
public final class QaCapeSwitch {
	private static volatile boolean recording;
	private static final List<String> CHANGES = new ArrayList<>();
	private static String last = "";
	private static long start;
	private static long frames;

	private QaCapeSwitch() {
	}

	public static String begin() {
		CHANGES.clear();
		last = "";
		frames = 0;
		start = System.nanoTime();
		recording = true;
		return "recording";
	}

	/** From the head of every frame (LegacyFrames.frame). */
	static void frame() {
		if (!recording) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) {
			return;
		}
		frames++;
		Identifier cape = mc.player.getCapeTextureLocation();
		String id = cape == null ? "none" : cape.toString();
		if (!id.equals(last)) {
			CHANGES.add(String.format(Locale.ROOT, "%.3f,%s", (System.nanoTime() - start) / 1e9, id));
			last = id;
		}
	}

	public static String end(String name) throws Exception {
		recording = false;
		Path out = new java.io.File(System.getProperty("flintqa.out", "."), "cape-switch-" + name + ".csv").toPath();
		Files.write(out, ("seconds,cape\n" + String.join("\n", CHANGES) + "\n").getBytes(StandardCharsets.UTF_8));
		long flint = CHANGES.stream().filter(c -> c.contains("store-capes/")).count();
		return "frames=" + frames + " changes=" + CHANGES.size() + " flintCapes=" + flint + " csv=" + out;
	}
}

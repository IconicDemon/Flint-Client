package com.flintclient.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * A first Play starts the game while Minecraft's assets are still downloading: the launcher starts Java once the libraries,
 * the client jar and Java itself are on disk, and finishes the assets beside the game's own start-up (the JVM, Fabric,
 * the mixins and Minecraft's bootstrap read no assets). Flint's client entry point calls {@link #await()} first: on every
 * line it runs in Minecraft's constructor, before the window and before anything reads the assets, and waits there until
 * the launcher says the assets are all in place.
 *
 * <p>The launcher names this launch's gate file ({@code -Dflint.assetGate}) and a token only this launch knows
 * ({@code -Dflint.assetGateToken}); a gate file left by another launch never matches. It writes the file, whole each time,
 * as {@code <token> wait}, {@code <token> done} or {@code <token> fail <reason>}, and rewrites it at least every few seconds
 * while it downloads. A launch without the property (the assets were already complete) never waits. Pure JDK: every line
 * compiles it, 1.8.9 too.
 */
public final class AssetGate {
	/** The launcher went quiet this long (its file not rewritten): it was closed or crashed, and the assets won't come. */
	static final long SILENT_MS = 60_000;
	private static final long POLL_MS = 100;

	private AssetGate() {
	}

	/** Waits until the launcher has put every asset in place; ends the game when it can't (the next Play downloads them). */
	public static void await() {
		String gate = System.getProperty("flint.assetGate");
		String token = System.getProperty("flint.assetGateToken");
		if (gate == null || gate.isEmpty() || token == null || token.isEmpty()) {
			return;
		}
		Path file = Paths.get(gate);
		long began = System.currentTimeMillis();
		FlintLog.LOGGER.info("Flint: the launcher is still downloading Minecraft's assets; waiting for them before the window opens (window open already: {})",
				windowOpen());
		long lastSign = began;
		for (;;) {
			Read read = read(file, token);
			long now = System.currentTimeMillis();
			switch (read.state) {
				case DONE:
					FlintLog.LOGGER.info("Flint: assets ready after {} ms (released at {})", now - began, now);
					return;
				case FAIL:
					stop("the launcher couldn't download Minecraft's assets: " + read.reason);
					return;
				case WAIT:
					lastSign = Math.max(lastSign, read.modified);
					break;
				default:
					break;
			}
			if (now - lastSign > SILENT_MS) {
				stop("the launcher stopped answering while it downloaded Minecraft's assets");
				return;
			}
			try {
				Thread.sleep(POLL_MS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return;
			}
		}
	}

	/**
	 * Whether Minecraft's window exists at the gate ({@code true}, {@code false}, or {@code unknown}), for the log the gate
	 * tests read: the gate must come before the window on every line. By reflection, so the class stays pure JDK, and only on a
	 * launch that waits. LWJGL 2's Display on 1.8.9; on the other lines the game's own window field, by its runtime name
	 * (26.x runs with Mojang's names, 1.21.x and 1.19.x with intermediary ones). Nothing here creates or changes a window.
	 */
	static String windowOpen() {
		ClassLoader loader = AssetGate.class.getClassLoader();
		try {
			// Loaded, not initialized: Display's own start-up (native libraries, the screen's mode) stays where 1.8.9 has it.
			Class<?> display = Class.forName("org.lwjgl.opengl.Display", false, loader);
			if (!initialized(display)) {
				return "false";
			}
			return String.valueOf(display.getMethod("isCreated").invoke(null));
		} catch (Throwable notLwjgl2) {
			// Not 1.8.9.
		}
		String[][] names = {{"net.minecraft.client.Minecraft", "getInstance", "getWindow"}, {"net.minecraft.class_310", "method_1551", "method_22683"}};
		for (String[] name : names) {
			try {
				Class<?> minecraft = Class.forName(name[0], false, loader);
				Object game = minecraft.getMethod(name[1]).invoke(null);
				return game == null ? "unknown" : String.valueOf(minecraft.getMethod(name[2]).invoke(game) != null);
			} catch (Throwable notThisLine) {
				// Another line's names.
			}
		}
		return "unknown";
	}

	/** Whether a class has run its static initializer (Java 8-21's Unsafe can tell without running it); true when unknown. */
	private static boolean initialized(Class<?> type) {
		try {
			java.lang.reflect.Field field = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
			field.setAccessible(true);
			Object unsafe = field.get(null);
			return !((Boolean) unsafe.getClass().getMethod("shouldBeInitialized", Class.class).invoke(unsafe, type));
		} catch (Throwable unknown) {
			return true;
		}
	}

	private static void stop(String why) {
		FlintLog.LOGGER.error("Flint: {}; closing before the window opens (Play again to finish the download)", why);
		System.exit(2);
	}

	enum State {
		WAIT,
		DONE,
		FAIL,
		/** No file yet, another launch's file, or one caught mid-write. */
		NONE
	}

	static final class Read {
		final State state;
		final String reason;
		final long modified;

		Read(State state, String reason, long modified) {
			this.state = state;
			this.reason = reason;
			this.modified = modified;
		}
	}

	/** The gate file as this launch reads it: only a line that starts with this launch's own token counts. */
	static Read read(Path file, String token) {
		try {
			long modified = Files.getLastModifiedTime(file).toMillis();
			String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8).trim();
			return parse(text, token, modified);
		} catch (NoSuchFileException e) {
			return new Read(State.NONE, "", 0);
		} catch (IOException | RuntimeException e) {
			return new Read(State.NONE, "", 0);
		}
	}

	static Read parse(String text, String token, long modified) {
		String prefix = token + " ";
		if (!text.startsWith(prefix)) {
			return new Read(State.NONE, "", 0);
		}
		String rest = text.substring(prefix.length());
		if (rest.equals("done")) {
			return new Read(State.DONE, "", modified);
		}
		if (rest.equals("wait")) {
			return new Read(State.WAIT, "", modified);
		}
		if (rest.startsWith("fail")) {
			return new Read(State.FAIL, rest.substring(4).trim(), modified);
		}
		return new Read(State.NONE, "", 0);
	}
}

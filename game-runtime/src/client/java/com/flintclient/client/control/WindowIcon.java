package com.flintclient.client.control;

import com.flintclient.client.FlintLog;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * The game window's icon: Flint's flame, the launcher's own icon art (app/src-tauri/icons), on the taskbar, in Alt+Tab and on
 * the title bar, instead of Minecraft's grass block or Java's coffee cup. Every line hands these pictures to the window the way
 * its own Minecraft sets its icon (26.3 and later: SDL; 1.19 to 26.2: GLFW; 1.8.9: LWJGL 2's Display), so the game's own code
 * does the work and nothing new runs at start-up but reading six small files.
 *
 * <p>Windows and Linux only: on macOS Minecraft's Dock icon stays as it is. When a picture is missing or isn't a whole PNG of
 * its size, Flint hands nothing and Minecraft's own icon stays; {@code -Dflint.windowIcon=false} turns it off.
 */
public final class WindowIcon {
	/** The sizes in the jar, largest first (Minecraft's own order): Windows picks 16 to 48 by display scale, Linux any. */
	public static final int[] SIZES = {256, 128, 64, 48, 32, 16};

	private static final String PATH = "/assets/flintclient/textures/window/icon_%d.png";
	private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
	private static @Nullable List<byte[]> loaded;

	private WindowIcon() {
	}

	/** Whether Flint sets the window icon in this game: Windows and Linux, unless turned off. */
	public static boolean wanted() {
		return wanted(System.getProperty("os.name", ""), System.getProperty("flint.windowIcon"));
	}

	static boolean wanted(String osName, @Nullable String setting) {
		if ("false".equalsIgnoreCase(setting)) {
			return false;
		}
		String os = osName.toLowerCase(Locale.ROOT);
		return os.startsWith("windows") || os.startsWith("linux");
	}

	/** Every size's PNG, largest first, or an empty list (Minecraft's icon stays) when any is missing or broken. */
	public static synchronized List<byte[]> pngs() {
		if (loaded == null) {
			loaded = load();
		}
		return loaded;
	}

	/** A fresh stream over one size's PNG (16, 32, ...), or null when that size isn't there. */
	public static @Nullable InputStream stream(int size) {
		List<byte[]> all = pngs();
		for (int i = 0; i < SIZES.length && i < all.size(); i++) {
			if (SIZES[i] == size) {
				return new ByteArrayInputStream(all.get(i));
			}
		}
		return null;
	}

	private static List<byte[]> load() {
		List<byte[]> all = new ArrayList<>(SIZES.length);
		for (int size : SIZES) {
			byte[] png = read(String.format(Locale.ROOT, PATH, size));
			if (png == null || !isPng(png, size)) {
				FlintLog.LOGGER.warn("Flint window icon: {}x{} picture missing or broken, Minecraft's icon stays", size, size);
				return List.of();
			}
			all.add(png);
		}
		return List.copyOf(all);
	}

	private static byte @Nullable [] read(String path) {
		try (InputStream in = WindowIcon.class.getResourceAsStream(path)) {
			return in == null ? null : in.readAllBytes();
		} catch (IOException e) {
			return null;
		}
	}

	/** Whether these bytes are a PNG of size x size (the signature, then the IHDR chunk's width and height). */
	static boolean isPng(byte[] png, int size) {
		if (png.length < 33) {
			return false;
		}
		for (int i = 0; i < PNG_SIGNATURE.length; i++) {
			if (png[i] != PNG_SIGNATURE[i]) {
				return false;
			}
		}
		boolean header = png[12] == 'I' && png[13] == 'H' && png[14] == 'D' && png[15] == 'R';
		return header && readInt(png, 16) == size && readInt(png, 20) == size;
	}

	private static int readInt(byte[] b, int at) {
		return (b[at] & 0xFF) << 24 | (b[at + 1] & 0xFF) << 16 | (b[at + 2] & 0xFF) << 8 | b[at + 3] & 0xFF;
	}
}

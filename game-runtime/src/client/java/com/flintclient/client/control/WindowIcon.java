package com.flintclient.client.control;

import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * The game window keeps Minecraft's own icon on every line, as in the official launcher; Flint sets no picture of its own.
 * One thing is added on Windows with Minecraft 26.3 and later: SDL gives its window class the icon of the program running the
 * game (Java's coffee cup, from javaw.exe), which Windows can show on the taskbar, so the class gets Minecraft's icon too
 * ({@link WindowIconWin32}), made from the same PNGs Minecraft reads for its window. This picks which of those pictures suits
 * a size. Pure JDK.
 */
public final class WindowIcon {
	private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

	private WindowIcon() {
	}

	/** Whether the window class gets Minecraft's icon in this game: Windows only (SDL's class icon is a Windows thing). */
	public static boolean classIconWanted() {
		return classIconWanted(System.getProperty("os.name", ""));
	}

	static boolean classIconWanted(String osName) {
		return osName.toLowerCase(Locale.ROOT).startsWith("windows");
	}

	/** The side of a square PNG (its IHDR width), or 0 when these bytes aren't a whole square PNG's header. */
	public static int side(byte @Nullable [] png) {
		if (png == null || png.length < 33) {
			return 0;
		}
		for (int i = 0; i < PNG_SIGNATURE.length; i++) {
			if (png[i] != PNG_SIGNATURE[i]) {
				return 0;
			}
		}
		if (png[12] != 'I' || png[13] != 'H' || png[14] != 'D' || png[15] != 'R') {
			return 0;
		}
		int width = readInt(png, 16);
		return width > 0 && width == readInt(png, 20) ? width : 0;
	}

	/**
	 * The picture for an icon of {@code size} px out of {@code pngs} (any order): the smallest square PNG at least that big
	 * (Windows scales it down), else the biggest there is; null when none is a square PNG.
	 */
	public static byte @Nullable [] pick(List<byte[]> pngs, int size) {
		byte[] fits = null;
		int fitsSide = Integer.MAX_VALUE;
		byte[] biggest = null;
		int biggestSide = 0;
		for (byte[] png : pngs) {
			int side = side(png);
			if (side <= 0) {
				continue;
			}
			if (side >= size && side < fitsSide) {
				fits = png;
				fitsSide = side;
			}
			if (side > biggestSide) {
				biggest = png;
				biggestSide = side;
			}
		}
		return fits != null ? fits : biggest;
	}

	private static int readInt(byte[] b, int at) {
		return (b[at] & 0xFF) << 24 | (b[at + 1] & 0xFF) << 16 | (b[at + 2] & 0xFF) << 8 | b[at + 3] & 0xFF;
	}
}

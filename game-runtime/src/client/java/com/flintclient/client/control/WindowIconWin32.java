package com.flintclient.client.control;

import com.flintclient.client.FlintLog;
import com.sun.jna.Memory;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import java.util.List;

/**
 * Windows, SDL windows (Minecraft 26.3 and later): Minecraft's own icon on the window's class as well. SDL gives its window
 * class the icon of the program running the game (Java's coffee cup, from javaw.exe), and Windows can show the class icon on
 * the taskbar, so the class gets Minecraft's icon too: two icons made once, at the system's icon sizes, from the PNGs Minecraft
 * read for its window ({@link WindowIcon#pick}), kept for the game's life. Never throws: without it the window keeps what SDL
 * set.
 */
public final class WindowIconWin32 {
	private static final int GCLP_HICON = -14;
	private static final int GCLP_HICONSM = -34;
	private static final int SM_CXICON = 11;
	private static final int SM_CXSMICON = 49;
	private static final int ICON_RESOURCE_VERSION = 0x00030000;

	private WindowIconWin32() {
	}

	/** Puts icons made from {@code pngs} on the class of this window (an HWND); false when it couldn't (then nothing changed). */
	public static boolean applyToClass(long hwnd, List<byte[]> pngs) {
		if (hwnd == 0L || pngs.isEmpty() || !WindowIcon.classIconWanted()) {
			return false;
		}
		try {
			NativeLibrary user32 = NativeLibrary.getInstance("user32");
			Pointer big = icon(user32, pngs, user32.getFunction("GetSystemMetrics").invokeInt(new Object[] {SM_CXICON}));
			Pointer small = icon(user32, pngs, user32.getFunction("GetSystemMetrics").invokeInt(new Object[] {SM_CXSMICON}));
			if (big == null || small == null) {
				return false;
			}
			Pointer window = new Pointer(hwnd);
			user32.getFunction("SetClassLongPtrW").invokeLong(new Object[] {window, GCLP_HICON, big});
			user32.getFunction("SetClassLongPtrW").invokeLong(new Object[] {window, GCLP_HICONSM, small});
			return true;
		} catch (RuntimeException | LinkageError e) {
			FlintLog.LOGGER.debug("Flint window icon: class icon not set", e);
			return false;
		}
	}

	/** An icon of this size from the nearest of Minecraft's pictures at least as big (Windows scales it), or null. */
	private static Pointer icon(NativeLibrary user32, List<byte[]> pngs, int size) {
		if (size <= 0) {
			return null;
		}
		byte[] picked = WindowIcon.pick(pngs, size);
		if (picked == null) {
			return null;
		}
		Memory bits = new Memory(picked.length);
		bits.write(0, picked, 0, picked.length);
		return user32.getFunction("CreateIconFromResourceEx")
			.invokePointer(new Object[] {bits, picked.length, 1, ICON_RESOURCE_VERSION, size, size, 0});
	}
}

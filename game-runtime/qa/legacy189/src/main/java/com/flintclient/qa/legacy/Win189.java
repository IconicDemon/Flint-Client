package com.flintclient.qa.legacy;

import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.Pointer;

/** The 1.8.9 game window's HWND (Flint's SwapWindow189) and client size, for QaPresentWatch189 and QaWinDrive189. Dev only. */
final class Win189 {
	private static final Memory RECT = new Memory(16);

	private Win189() {
	}

	static long hwnd() {
		try {
			Object h = Class.forName("com.flintclient.legacy.swap.SwapWindow189").getMethod("hwnd").invoke(null);
			return h == null ? 0 : Pointer.nativeValue((Pointer) h);
		} catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
			return 0;
		}
	}

	/** GetClientRect; null when it fails. Render thread (one shared buffer). */
	static int[] client(long hwnd) {
		if (hwnd == 0) {
			return null;
		}
		if (Function.getFunction("user32", "GetClientRect").invokeInt(new Object[] {new Pointer(hwnd), RECT}) == 0) {
			return null;
		}
		return new int[] {RECT.getInt(8) - RECT.getInt(0), RECT.getInt(12) - RECT.getInt(4)};
	}
}

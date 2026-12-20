package com.flintclient.qa;

import net.minecraft.client.Minecraft;

/**
 * QaHiRate's mouse reports on the GLFW lines (26.1, 26.2, 1.21.x, 1.19.x; the SDL lines have their own): a WM_MOUSEMOVE posted
 * to the game's own window per report, so each goes through Windows' message queue, GLFW's window procedure and its cursor
 * callback, as a raw-input mouse's WM_INPUT does (posted messages are never coalesced). The pointer is at X0 + the sweep's
 * position. Windows only; the real pointer never moves.
 */
final class QaHiRateSender {
	interface User32 extends com.sun.jna.Library {
		boolean PostMessageW(com.sun.jna.Pointer hwnd, int msg, long wParam, long lParam);

		com.sun.jna.Pointer FindWindowExW(com.sun.jna.Pointer parent, com.sun.jna.Pointer after, com.sun.jna.WString cls, com.sun.jna.WString title);

		int GetWindowThreadProcessId(com.sun.jna.Pointer hwnd, com.sun.jna.ptr.IntByReference pid);
	}

	static final int X0 = 100;
	static final int Y0 = 300;
	private static final int WM_MOUSEMOVE = 0x0200;
	private static User32 user32;
	private static com.sun.jna.Pointer target;

	private QaHiRateSender() {
	}

	static String prepare(Minecraft mc) throws Exception {
		// The game's own GLFW window (class GLFW30) among this process's: by process, not through Window's methods, whose
		// names differ per line and are intermediary at run time on 1.21.x.
		user32 = com.sun.jna.Native.load("user32", User32.class);
		long self = ProcessHandle.current().pid();
		com.sun.jna.WString glfw = new com.sun.jna.WString("GLFW30");
		com.sun.jna.Pointer hwnd = null;
		while ((hwnd = user32.FindWindowExW(null, hwnd, glfw, null)) != null) {
			com.sun.jna.ptr.IntByReference pid = new com.sun.jna.ptr.IntByReference();
			user32.GetWindowThreadProcessId(hwnd, pid);
			if (pid.getValue() == self) {
				target = hwnd;
				return "WM_MOUSEMOVE posted to the game window";
			}
		}
		throw new IllegalStateException("no GLFW window of this process");
	}

	/** One report: the pointer {@code dx} further, at the sweep's {@code pos}. False when Windows refused it (queue full). */
	static boolean send(int dx, int pos) {
		return user32.PostMessageW(target, WM_MOUSEMOVE, 0, ((long) Y0 << 16) | (X0 + pos));
	}

	static void done() {
	}
}

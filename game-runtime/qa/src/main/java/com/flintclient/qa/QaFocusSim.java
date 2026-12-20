package com.flintclient.qa;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * A focus loss and return with nothing brought forward (dev only), on the GLFW lines (26.1, 26.2, 1.21.x, 1.19.x; 26.3 and
 * 26.4 have their own): the messages Windows sends a window that loses and gets back the keyboard focus (WM_KILLFOCUS,
 * WM_SETFOCUS) are posted to the hidden game's own window. GLFW's handling (the focus callback, its minimise-on-focus-loss for
 * a monitor fullscreen window) and Minecraft's then run as on an Alt+Tab, while the PC's foreground window, cursor and screen
 * are never touched. QaFocus's per-frame record shows when the game noticed and whether it kept drawing.
 * <ul>
 * <li>{@code call com.flintclient.qa.QaFocusSim.cycle NAME HOLD_MS}: loses the focus now and gets it back HOLD_MS later (on
 * its own thread), checking every 5 ms whether the window got minimised;</li>
 * <li>{@code call com.flintclient.qa.QaFocusSim.report NAME}: the two message times (QaFocus's clock) and the minimise check,
 * also written to focus-sim-NAME.txt.</li>
 * </ul>
 */
public final class QaFocusSim {
	interface User32 extends com.sun.jna.Library {
		boolean PostMessageW(com.sun.jna.Pointer hwnd, int msg, long wParam, long lParam);

		com.sun.jna.Pointer FindWindowExW(com.sun.jna.Pointer parent, com.sun.jna.Pointer after, com.sun.jna.WString cls, com.sun.jna.WString title);

		int GetWindowThreadProcessId(com.sun.jna.Pointer hwnd, com.sun.jna.ptr.IntByReference pid);

		boolean IsIconic(com.sun.jna.Pointer hwnd);
	}

	private static final int WM_SETFOCUS = 0x0007;
	private static final int WM_KILLFOCUS = 0x0008;
	private static volatile double outAt;
	private static volatile double inAt;
	private static volatile boolean minimised;
	private static volatile String error;

	private QaFocusSim() {
	}

	public static String cycle(String name, int holdMs) {
		User32 user32 = com.sun.jna.Native.load("user32", User32.class);
		com.sun.jna.Pointer hwnd = window(user32);
		if (hwnd == null) {
			return "focus sim " + name + ": no GLFW window of this process";
		}
		outAt = 0;
		inAt = 0;
		minimised = false;
		error = null;
		Thread t = new Thread(() -> {
			try {
				outAt = QaFocus.now();
				user32.PostMessageW(hwnd, WM_KILLFOCUS, 0, 0);
				long end = System.nanoTime() + holdMs * 1_000_000L;
				while (System.nanoTime() < end) {
					minimised |= user32.IsIconic(hwnd);
					Thread.sleep(5);
				}
				inAt = QaFocus.now();
				user32.PostMessageW(hwnd, WM_SETFOCUS, 0, 0);
			} catch (Exception e) {
				error = e.toString();
			}
		}, "flintqa-focus-sim");
		t.setDaemon(true);
		t.start();
		return "focus sim " + name + ": WM_KILLFOCUS now, WM_SETFOCUS in " + holdMs + " ms";
	}

	public static String report(String name) throws Exception {
		String line = String.format(Locale.ROOT, "focus-sim %s out=%.3f in=%.3f minimised=%s%s", name, outAt, inAt, minimised,
			error == null ? "" : " error=" + error);
		Files.writeString(Path.of(System.getProperty("flintqa.out", ".")).resolve("focus-sim-" + name + ".txt"), line + "\n",
			StandardCharsets.UTF_8);
		return line;
	}

	private static com.sun.jna.Pointer window(User32 user32) {
		long self = ProcessHandle.current().pid();
		com.sun.jna.WString glfw = new com.sun.jna.WString("GLFW30");
		com.sun.jna.Pointer hwnd = null;
		while ((hwnd = user32.FindWindowExW(null, hwnd, glfw, null)) != null) {
			com.sun.jna.ptr.IntByReference pid = new com.sun.jna.ptr.IntByReference();
			user32.GetWindowThreadProcessId(hwnd, pid);
			if (pid.getValue() == self) {
				return hwnd;
			}
		}
		return null;
	}
}

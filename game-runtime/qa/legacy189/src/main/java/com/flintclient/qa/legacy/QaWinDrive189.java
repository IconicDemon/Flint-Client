package com.flintclient.qa.legacy;

import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.Pointer;

/**
 * Window changes as the window system makes them (dev only, Windows), for QaPresentWatch189 (1.8.9 copy of the modern QaWinDrive): from a thread of their own through
 * user32, so the game hears of them as of a player's (WM_SIZE and friends, handled at its next event poll) rather than by asking
 * Minecraft to resize. Display modes are never touched; nothing is activated except by maximise.
 * <ul>
 * <li>{@code call com.flintclient.qa.legacy.QaWinDrive189.run drag}: the right edge, then the left edge, dragged out and back in 20 px steps
 * every 16 ms, then a few odd sizes;</li>
 * <li>{@code ...run max}: maximise and restore, twice;</li>
 * <li>{@code ...run snap}: the half-screen places (left and right 960 x 1080, top and bottom 1920 x 540), then back;</li>
 * <li>{@code ...run focus}: the focus lost and back twice, as on an Alt+Tab (WM_ACTIVATE and WM_KILLFOCUS / WM_SETFOCUS posted
 * to the hidden window; the PC's foreground window is never touched).</li>
 * </ul>
 * Returns at once; the tour sleeps while it runs (about 10, 7 and 7 s).
 */
public final class QaWinDrive189 {
	private static final int SWP_NOZORDER = 0x4;
	private static final int SWP_NOACTIVATE = 0x10;
	private static final int SW_MAXIMIZE = 3;
	private static final int SW_RESTORE = 9;
	private static final int WM_ACTIVATE = 0x0006;
	private static final int WM_SETFOCUS = 0x0007;
	private static final int WM_KILLFOCUS = 0x0008;
	private static volatile String last = "idle";

	private QaWinDrive189() {
	}

	public static String run(String plan) {
		long handle = Win189.hwnd();
		if (handle == 0) {
			return "no window";
		}
		Pointer hwnd = new Pointer(handle);
		Thread t = new Thread(() -> {
			try {
				switch (plan) {
					case "drag" -> drag(hwnd);
					case "max" -> max(hwnd);
					case "snap" -> snap(hwnd);
					case "focus" -> focus(hwnd);
					default -> last = "unknown plan " + plan;
				}
				last = plan + " done";
			} catch (Exception e) {
				last = plan + " failed: " + e;
			}
			QaPresentWatch189.phase("idle");
		}, "flintqa-win-drive");
		t.setDaemon(true);
		t.start();
		return "drive " + plan;
	}

	public static String state() {
		return last;
	}

	private static int[] rect(Pointer hwnd) {
		Memory r = new Memory(16);
		Function.getFunction("user32", "GetWindowRect").invokeInt(new Object[] {hwnd, r});
		return new int[] {r.getInt(0), r.getInt(4), r.getInt(8) - r.getInt(0), r.getInt(12) - r.getInt(4)};
	}

	private static void place(Pointer hwnd, int x, int y, int w, int h) {
		Function.getFunction("user32", "SetWindowPos").invokeInt(new Object[] {hwnd, Pointer.NULL, x, y, w, h, SWP_NOZORDER | SWP_NOACTIVATE});
		QaPresentWatch189.changed();
	}

	private static void show(Pointer hwnd, int how) {
		Function.getFunction("user32", "ShowWindow").invokeInt(new Object[] {hwnd, how});
		QaPresentWatch189.changed();
	}

	private static void drag(Pointer hwnd) throws InterruptedException {
		int[] r = rect(hwnd);
		QaPresentWatch189.phase("drag right edge out");
		for (int i = 1; i <= 20; i++) {
			place(hwnd, r[0], r[1], r[2] + 20 * i, r[3] + 12 * i);
			Thread.sleep(16);
		}
		QaPresentWatch189.phase("drag right edge in");
		for (int i = 19; i >= 0; i--) {
			place(hwnd, r[0], r[1], r[2] + 20 * i, r[3] + 12 * i);
			Thread.sleep(16);
		}
		Thread.sleep(500);
		QaPresentWatch189.phase("drag left edge out");
		for (int i = 1; i <= 15; i++) {
			place(hwnd, r[0] - 20 * i, r[1], r[2] + 20 * i, r[3]);
			Thread.sleep(16);
		}
		QaPresentWatch189.phase("drag left edge in");
		for (int i = 14; i >= 0; i--) {
			place(hwnd, r[0] - 20 * i, r[1], r[2] + 20 * i, r[3]);
			Thread.sleep(16);
		}
		Thread.sleep(500);
		QaPresentWatch189.phase("drag fast (no waits)");
		for (int i = 1; i <= 30; i++) {
			place(hwnd, r[0], r[1], r[2] + 7 * i, r[3] + 5 * i);
		}
		for (int i = 29; i >= 0; i--) {
			place(hwnd, r[0], r[1], r[2] + 7 * i, r[3] + 5 * i);
		}
		Thread.sleep(500);
		for (int[] odd : new int[][] {{1, 1}, {3, 1}, {1, 3}, {-1, -1}}) {
			QaPresentWatch189.phase("odd size " + (r[2] + odd[0]) + "x" + (r[3] + odd[1]) + " (window)");
			place(hwnd, r[0], r[1], r[2] + odd[0], r[3] + odd[1]);
			Thread.sleep(600);
		}
		QaPresentWatch189.phase("drag back");
		place(hwnd, r[0], r[1], r[2], r[3]);
		Thread.sleep(800);
	}

	private static void max(Pointer hwnd) throws InterruptedException {
		for (int i = 0; i < 2; i++) {
			QaPresentWatch189.phase("maximise");
			show(hwnd, SW_MAXIMIZE);
			Thread.sleep(1500);
			QaPresentWatch189.phase("restore");
			show(hwnd, SW_RESTORE);
			Thread.sleep(1500);
		}
	}

	private static void snap(Pointer hwnd) throws InterruptedException {
		int[] r = rect(hwnd);
		int[][] places = {{0, 0, 960, 1080}, {960, 0, 960, 1080}, {0, 0, 1920, 540}, {0, 540, 1920, 540}};
		String[] names = {"snap left 960x1080", "snap right 960x1080", "snap top 1920x540", "snap bottom 1920x540"};
		for (int i = 0; i < places.length; i++) {
			QaPresentWatch189.phase(names[i]);
			place(hwnd, places[i][0], places[i][1], places[i][2], places[i][3]);
			Thread.sleep(1200);
		}
		QaPresentWatch189.phase("unsnap");
		place(hwnd, r[0], r[1], r[2], r[3]);
		Thread.sleep(1200);
	}

	private static void post(Pointer hwnd, int msg, long wParam) {
		Function.getFunction("user32", "PostMessageW").invokeInt(new Object[] {hwnd, msg, new Pointer(wParam), Pointer.NULL});
	}

	private static void focus(Pointer hwnd) throws InterruptedException {
		for (int i = 0; i < 2; i++) {
			QaPresentWatch189.phase("focus lost");
			post(hwnd, WM_ACTIVATE, 0);
			post(hwnd, WM_KILLFOCUS, 0);
			Thread.sleep(1200);
			QaPresentWatch189.phase("focus back");
			post(hwnd, WM_ACTIVATE, 1);
			post(hwnd, WM_SETFOCUS, 0);
			Thread.sleep(1200);
		}
	}
}

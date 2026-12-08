package com.flintclient.qa;

import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.client.Minecraft;

/**
 * How soon a mouse movement reaches the game (dev only): a background thread posts WM_MOUSEMOVE messages to the game's own
 * (hidden) window, as Windows does for a real mouse over it (the real cursor never moves, nothing is clicked), and the game's
 * cursor callback ({@code MouseHandler.onMove}, run when GLFW hands over the window's events) notes how long each took and
 * how many frames read their input ({@code handleAccumulatedMovement}) before it arrived. 0 frames is as soon as it can be:
 * the next frame uses it.
 *
 * <p>{@code call com.flintclient.qa.QaInputProbe.start COUNT}, then {@code call com.flintclient.qa.QaInputProbe.result}.
 */
public final class QaInputProbe {
	interface User32 extends com.sun.jna.Library {
		boolean PostMessageW(com.sun.jna.Pointer hwnd, int msg, long wParam, long lParam);
	}

	private static final int WM_MOUSEMOVE = 0x0200;
	private static final AtomicLong FRAMES = new AtomicLong();
	private static volatile long postedAt;
	private static volatile long framesAtPost;
	private static volatile boolean waiting;
	private static long[] delays = new long[0];
	private static long[] lateFrames = new long[0];
	private static volatile int got;

	private QaInputProbe() {
	}

	public static String start(int count) throws Exception {
		long window = Minecraft.getInstance().getWindow().getWindow();
		// Through reflection: LWJGL is not on the QA mod's compile class path on every line.
		long hwnd = (long) Class.forName("org.lwjgl.glfw.GLFWNativeWin32").getMethod("glfwGetWin32Window", long.class).invoke(null, window);
		User32 user32 = com.sun.jna.Native.load("user32", User32.class);
		com.sun.jna.Pointer target = new com.sun.jna.Pointer(hwnd);
		delays = new long[count];
		lateFrames = new long[count];
		got = 0;
		Thread t = new Thread(() -> {
			java.util.Random random = new java.util.Random(20261127);
			for (int i = 0; i < count; i++) {
				try {
					// A random spot in the frame: 20-45 ms apart.
					Thread.sleep(20 + random.nextInt(26));
				} catch (InterruptedException e) {
					return;
				}
				int x = 200 + (i % 2 == 0 ? i % 50 : 100 + i % 50);
				int y = 300 + i % 7;
				framesAtPost = FRAMES.get();
				postedAt = System.nanoTime();
				waiting = true;
				user32.PostMessageW(target, WM_MOUSEMOVE, 0, ((long) y << 16) | x);
				long until = System.nanoTime() + 200_000_000L;
				while (waiting && System.nanoTime() < until) {
					Thread.onSpinWait();
				}
				waiting = false;
			}
		}, "QA input probe");
		t.setDaemon(true);
		t.start();
		return "r22probe posting " + count + " mouse moves to the game window";
	}

	/** MouseHandler.onMove (head): a cursor event reached the game. */
	public static void moved() {
		if (!waiting) {
			return;
		}
		int i = got;
		if (i < delays.length) {
			delays[i] = System.nanoTime() - postedAt;
			lateFrames[i] = FRAMES.get() - framesAtPost;
			got = i + 1;
		}
		waiting = false;
	}

	/** MouseHandler.handleAccumulatedMovement (head): a frame reads its mouse input. */
	public static void frame() {
		FRAMES.incrementAndGet();
	}

	public static String result() {
		int n = Math.min(got, delays.length);
		if (n == 0) {
			return "r22probe none arrived";
		}
		long[] d = Arrays.copyOf(delays, n);
		Arrays.sort(d);
		int[] late = new int[3];
		for (int i = 0; i < n; i++) {
			late[(int) Math.min(2, lateFrames[i])]++;
		}
		Minecraft mc = Minecraft.getInstance();
		return String.format(Locale.ROOT, "r22probe n=%d delay median=%.2fms p90=%.2fms max=%.2fms frames-before-arrival 0:%d 1:%d 2+:%d fpsCap=%s", n,
			d[n / 2] / 1e6, d[Math.min(n - 1, (int) (n * 0.9))] / 1e6, d[n - 1] / 1e6, late[0], late[1], late[2], mc.options.framerateLimit().get());
	}
}

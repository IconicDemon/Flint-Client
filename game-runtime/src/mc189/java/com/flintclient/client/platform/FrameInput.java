package com.flintclient.client.platform;

import java.nio.ByteBuffer;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import org.lwjgl.input.Mouse;

/**
 * Flint's own screens on 1.8.9 read their mouse and keyboard every frame (FrameInputMixin, between the game's ticks and the
 * frame's drawing), not only in the game's 20-a-second tick: a click or a key there shows on the very next frame instead of
 * up to 50 ms later, as on the newer lines. Only a Flint screen ({@link HostScreen}): Minecraft's screens and the game's own
 * input keep vanilla's tick; the tick then finds the queue already read, so nothing is handled twice. Render thread.
 */
public final class FrameInput {
	/** Off: Flint's screens wait for the tick as before (QA compares both). */
	static volatile boolean perFrame = true;

	private FrameInput() {
	}

	/** Each frame, after the game's ticks and before drawing: a Flint screen takes the input queued since the last frame. */
	public static void frame(Minecraft mc) {
		Screen screen = mc.screen;
		if (perFrame && screen instanceof HostScreen) {
			screen.handleInputs();
		}
		// After the screen read its queue, as a real event lands at the end of a frame (Display.update): it waits for the next.
		qaInject();
	}

	// ---- QA: how long an input event waits before a Flint screen handles it ----

	private static int toInject;
	private static int injected;
	private static int handled;
	private static long[] ages = new long[1024];
	private static int x;

	/**
	 * QA: queues {@code count} mouse moves, one a frame, into LWJGL's own mouse queue as real input arrives (timestamped now),
	 * with Flint's per-frame input on or off; {@link #qaInputAgeResult} then tells how long each waited to be handled.
	 */
	public static String qaInputAge(int count, String perFrameInput) {
		perFrame = Boolean.parseBoolean(perFrameInput);
		toInject = count;
		injected = 0;
		handled = 0;
		ages = new long[Math.max(16, count)];
		return "injecting " + count + " mouse moves, per-frame input " + perFrame;
	}

	public static String qaInputAgeResult() {
		perFrame = true;
		int n = Math.min(handled, ages.length);
		if (n == 0) {
			return "no events handled (" + injected + " injected)";
		}
		long[] s = Arrays.copyOf(ages, n);
		Arrays.sort(s);
		return String.format(java.util.Locale.ROOT, "%d injected, %d handled: wait median %.1f ms, p90 %.1f ms, max %.1f ms", injected,
			handled, s[n / 2] / 1e6, s[Math.min(n - 1, (int) (n * 0.9))] / 1e6, s[n - 1] / 1e6);
	}

	/** A mouse event reached a Flint screen: its wait, when it is one QA queued. */
	static void handledMouse() {
		long nanos = Mouse.getEventNanoseconds();
		if ((nanos & 0xF) != 0xA || injected == 0) {
			return; // not ours (QA stamps its events with a marker in the low bits)
		}
		long age = System.nanoTime() - nanos;
		if (handled < ages.length) {
			ages[handled] = age;
		}
		handled++;
	}

	private static void qaInject() {
		if (toInject <= 0 || !Mouse.isCreated()) {
			return;
		}
		try {
			java.lang.reflect.Field f = Mouse.class.getDeclaredField("readBuffer");
			f.setAccessible(true);
			ByteBuffer rb = (ByteBuffer) f.get(null);
			rb.compact();
			x = (x + 37) % 400;
			rb.put((byte) -1).put((byte) 0).putInt(200 + x).putInt(300).putInt(0).putLong((System.nanoTime() & ~0xFL) | 0xA);
			rb.flip();
			toInject--;
			injected++;
		} catch (ReflectiveOperationException | RuntimeException e) {
			toInject = 0;
		}
	}
}

package com.flintclient.client.control.hud.render;

/**
 * The last 20 seconds of frames per second, one reading every 250 ms, kept all the time while in a world (the HUD's frames count
 * them), so Home's Performance card has a full graph the moment the menu opens. A few arithmetic operations a frame, no
 * allocation. Render thread only.
 */
public final class FpsHistory {
	/** One reading every 250 ms. */
	static final long STEP_NANOS = 250_000_000L;
	/** 80 readings: 20 seconds. */
	public static final int SIZE = 80;
	/** A gap this long (no frames: paused, minimised, a load) starts the count again instead of reading one low value. */
	static final long GAP_NANOS = 1_000_000_000L;
	private static final int[] RING = new int[SIZE];
	private static int next;
	private static int count;
	private static long stepStart;
	private static long lastFrame;
	private static int frames;
	/** The last frame the HUD counted (the menu counts only while the HUD isn't). */
	private static long hudFrameAt;

	private FpsHistory() {
	}

	/** A frame the HUD drew at {@code now} (nanoseconds). */
	static void hudFrame(long now) {
		hudFrameAt = now;
		frame(now);
	}

	/** A frame a menu drew at {@code now}: counted only when the HUD hasn't counted one for half a second (it is hidden). */
	public static void menuFrame(long now) {
		if (now - hudFrameAt > STEP_NANOS * 2) {
			frame(now);
		}
	}

	static void frame(long now) {
		if (stepStart == 0 || now - lastFrame > GAP_NANOS) {
			stepStart = now;
			frames = 0;
			lastFrame = now;
			return;
		}
		lastFrame = now;
		frames++;
		long span = now - stepStart;
		if (span >= STEP_NANOS) {
			RING[next] = Math.round(frames * 1_000_000_000F / span);
			next = (next + 1) % SIZE;
			count = Math.min(SIZE, count + 1);
			stepStart = now;
			frames = 0;
		}
	}

	/** How many readings there are (0 to {@link #SIZE}). */
	public static int count() {
		return count;
	}

	/** Reading {@code i}, 0 the oldest kept to {@code count() - 1} the newest. */
	public static int at(int i) {
		return RING[Math.floorMod(next - count + i, SIZE)];
	}

	/** The newest reading, or -1 with none yet. */
	public static int latest() {
		return count == 0 ? -1 : at(count - 1);
	}

	/** Forgets every reading (tests). */
	static void clear() {
		next = 0;
		count = 0;
		stepStart = 0;
		lastFrame = 0;
		frames = 0;
		hudFrameAt = 0;
	}
}

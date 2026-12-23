package com.flintclient.client.season;

/**
 * Where the UI drew in the last frame, so the season's snow (drawn first, under the screen) leaves those boxes empty: no
 * flake in a word, on a button or behind a see-through panel (audits G10 and A9, 12-20). The canvas records what it draws
 * from the end of one snowfall to the start of the next ({@link #recording}); a snowfall uses the boxes the frame before
 * drew. Screen-sized veils and faint washes are not UI and are left out. Render thread only; nothing is allocated per frame.
 */
public final class SnowShield {
	/** Boxes kept a frame at most: past this a frame's further draws are not recorded (the snow then simply has fewer gaps). */
	static final int MAX = 384;
	/** Pixels kept clear around each box. */
	static final int PAD = 6;
	/** Boxes older than this (the last snowfall was long ago: a world was played) are not used. */
	static final long STALE_NS = 1_000_000_000L;

	/** Read by the canvas before each draw: on from the end of one snowfall to the start of the next. */
	public static boolean recording;
	private static int[] next = new int[MAX * 4];
	private static int nextN;
	private static int[] used = new int[MAX * 4];
	private static int usedN;
	private static long openedAt = Long.MIN_VALUE / 2;
	private static long bigArea = Long.MAX_VALUE;

	private SnowShield() {
	}

	/**
	 * Before a snowfall over {@code wPx × hPx}: the boxes the UI drew since the last one are this one's (none when that was
	 * long ago), and recording stops while the snow and the scene draw.
	 */
	static void take(int wPx, int hPx, long nowNs) {
		recording = false;
		int[] swap = used;
		used = next;
		next = swap;
		usedN = nowNs - openedAt <= STALE_NS ? nextN : 0;
		nextN = 0;
		// A box over more than a third of the window is a veil or a page wash, not a control or a line of text.
		bigArea = Math.max(1L, (long) wPx * hPx / 3);
	}

	/** After a snowfall: everything drawn from here to the next one is the UI. */
	static void open(long nowNs) {
		openedAt = nowNs;
		nextN = 0;
		recording = true;
	}

	/** Recording stops (the season ended, or the snow is off). */
	static void stop() {
		recording = false;
		nextN = 0;
		usedN = 0;
	}

	/** A box the UI drew, in window pixels, at colour {@code argb} (a faint one, under 10 % alpha, is left out). */
	public static void add(int x0, int y0, int x1, int y1, int argb) {
		if (nextN >= MAX) {
			// Full: the canvas stops asking until the next snowfall (in a world, nothing is recorded after the first few draws).
			recording = false;
			return;
		}
		if (x1 <= x0 || y1 <= y0 || (argb >>> 24) < 0x1A || (long) (x1 - x0) * (y1 - y0) > bigArea) {
			return;
		}
		int k = nextN++ * 4;
		next[k] = x0 - PAD;
		next[k + 1] = y0 - PAD;
		next[k + 2] = x1 + PAD;
		next[k + 3] = y1 + PAD;
	}

	/** Whether a flake {@code size} pixels square at ({@code x}, {@code y}) would touch a box the UI drew. */
	static boolean covered(int x, int y, int size) {
		int[] r = used;
		for (int i = 0, n = usedN * 4; i < n; i += 4) {
			if (x + size > r[i] && x < r[i + 2] && y + size > r[i + 1] && y < r[i + 3]) {
				return true;
			}
		}
		return false;
	}

	/** Boxes in use this frame (tests). */
	static int boxes() {
		return usedN;
	}
}

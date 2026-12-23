package com.flintclient.client.backdrop.live;

import java.util.function.IntUnaryOperator;

/**
 * The cloud deck drifting over a still at rest: each step draws the sky alone, only where the still shows sky, and lays it
 * over the still at the share the sky has in each pixel (open sky: the sky now; the scene's edges: the still with the sky's
 * change mixed in); the scene's pixels are copied as they are, never redrawn.
 */
public final class LiveDrift {
	public final int w;
	public final int h;
	/** The still at drift 0 through the layout (opaque), copied whole each step. */
	private final int[] laid;
	/** The still at drift 0 (0xRRGGBB), for the edges' blend. */
	private final int[] base;
	private final byte[] cover;
	/** The pixels with any sky, in order: the only ones a step touches. */
	private final int[] skyAt;
	/** The sky alone at drift 0 there (for the edges), and the sky now (drawn each step). */
	private final int[] sky0;
	private final int[] now;

	private LiveDrift(int[] argb, byte[] cover, int w, int h, IntUnaryOperator layout) {
		this.w = w;
		this.h = h;
		int n = w * h;
		this.base = new int[n];
		this.laid = new int[n];
		int open = 0;
		for (int k = 0; k < n; k++) {
			base[k] = argb[k] & 0xFFFFFF;
			laid[k] = layout.applyAsInt(base[k] | 0xFF000000);
			if (cover[k] != 0) {
				open++;
			}
		}
		this.cover = cover;
		this.skyAt = new int[open];
		for (int k = 0, j = 0; k < n; k++) {
			if (cover[k] != 0) {
				skyAt[j++] = k;
			}
		}
		this.sky0 = new int[n];
		this.now = new int[n];
	}

	/**
	 * The drift over {@code argb} (the still, drift 0) with its sky {@code cover}, written through {@code layout}; the sky at
	 * drift 0 is drawn now (set the sky's drift to 0 first).
	 */
	public static LiveDrift start(LiveRenderer r, LiveRenderer.Camera camera, int w, int h, int[] argb, byte[] cover, IntUnaryOperator layout)
		throws Exception {
		LiveDrift d = new LiveDrift(argb, cover, w, h, layout);
		r.skyOnly(camera, w, h, cover, d.sky0);
		return d;
	}

	/** The still with the deck where the sky now has it (set its drift first), through the layout, into {@code out}. */
	public void frame(LiveRenderer r, LiveRenderer.Camera camera, IntUnaryOperator layout, int[] out) throws Exception {
		r.skyOnly(camera, w, h, cover, now);
		compose(laid, base, cover, skyAt, sky0, now, layout, out);
	}

	/**
	 * The still ({@code laid}, through the layout) with the sky {@code now} over the pixels {@code skyAt}: open sky is the sky
	 * now; a pixel shared with the scene is the still with the sky's change since {@code sky0} at the sky's share. Pure.
	 */
	static void compose(int[] laid, int[] base, byte[] cover, int[] skyAt, int[] sky0, int[] now, IntUnaryOperator layout, int[] out) {
		System.arraycopy(laid, 0, out, 0, laid.length);
		for (int k : skyAt) {
			int a = cover[k] & 255;
			int c;
			if (a == 255) {
				c = now[k] & 0xFFFFFF;
			} else {
				int s1 = now[k];
				int s0 = sky0[k];
				int b = base[k];
				int rr = clamp(((b >> 16) & 255) + (((s1 >> 16) & 255) - ((s0 >> 16) & 255)) * a / 255);
				int gg = clamp(((b >> 8) & 255) + (((s1 >> 8) & 255) - ((s0 >> 8) & 255)) * a / 255);
				int bb = clamp((b & 255) + ((s1 & 255) - (s0 & 255)) * a / 255);
				c = rr << 16 | gg << 8 | bb;
			}
			out[k] = layout.applyAsInt(c | 0xFF000000);
		}
	}

	private static int clamp(int v) {
		return v < 0 ? 0 : v > 255 ? 255 : v;
	}
}

package com.flintclient.client.render;

/**
 * Sharp half-step GUI scaling ({@link SharpGui}) on the lines that switch targets while the GUI draws (1.21.1, 1.19.x): the clip
 * (scissor box) Minecraft last gave in window pixels, kept so it can be set again for whichever target is bound. A clip set while
 * one target is bound stays in GL across a switch, in the old target's pixels (1.2x off at 2.5); so on every switch the box is
 * set again, scaled for the larger target or as given for the window. No Minecraft, no GL. Render thread.
 */
public final class SharpScissor {
	private int x;
	private int y;
	private int w;
	private int h;
	/** Whether a box is set (a disabled clip needs nothing on a switch: the next one is set, and scaled, when it is enabled). */
	private boolean set;

	/** Notes the box Minecraft gives, in window pixels. */
	public void set(int x, int y, int w, int h) {
		this.x = x;
		this.y = y;
		this.w = w;
		this.h = h;
		set = true;
	}

	/** The clip is switched off. */
	public void clear() {
		set = false;
	}

	/** Whether a box is set. */
	public boolean isSet() {
		return set;
	}

	/**
	 * The box to set after a switch, into {@code out} (x, y, width, height): scaled by the target's size over the window's when
	 * {@code intoTarget}, as given otherwise. False (nothing to set) when no box is set.
	 */
	public boolean forTarget(boolean intoTarget, int targetW, int targetH, int windowW, int windowH, int[] out) {
		if (!set) {
			return false;
		}
		if (intoTarget) {
			scale(x, y, w, h, targetW / (double) Math.max(1, windowW), targetH / (double) Math.max(1, windowH), out);
		} else {
			out[0] = x;
			out[1] = y;
			out[2] = w;
			out[3] = h;
		}
		return true;
	}

	/**
	 * A box in window pixels scaled by ({@code kx}, {@code ky}) into {@code out}: both edges rounded, so boxes that touch on the
	 * window still touch in the target.
	 */
	public static int[] scale(int x, int y, int w, int h, double kx, double ky, int[] out) {
		int x0 = (int) Math.round(x * kx);
		int y0 = (int) Math.round(y * ky);
		out[0] = x0;
		out[1] = y0;
		out[2] = Math.max(0, (int) Math.round((x + w) * kx) - x0);
		out[3] = Math.max(0, (int) Math.round((y + h) * ky) - y0);
		return out;
	}
}

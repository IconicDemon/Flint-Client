package com.flintclient.client.ui.kit;

/**
 * The one mouse-wheel feel of every Flint list and page (owner 12-21: "very slow scroll" in places). Pure, so it is tested.
 *
 * <ul>
 *   <li>A wheel notch moves a ninth of the window's height ({@link #notchFor}: 120 px at 1080p, 60 kit units, about one and a
 *       half settings rows or half a mod tile row), the same in every area; a view shorter than {@link #MAX_SHARE} of that moves
 *       at most that share of its height a notch, so nothing jumps past.</li>
 *   <li>The view eases to where the wheel sent it with time constant {@link #TAU} (there in about 100 ms), by the clock, the frame
 *       step capped at 0.1 s; notches in quick succession add to the target, so it never lags behind the wheel.</li>
 *   <li>A fine delta (a trackpad, a high-resolution wheel: not a whole number of notches) moves the view at once, 1:1.</li>
 *   <li>Every engine hands over notches: 1.0 per notch (fractions for fine deltas). 1.8.9's LWJGL 2 counts 120 per notch on every
 *       OS ({@link #fromLwjgl2}).</li>
 * </ul>
 */
public final class WheelStep {
	/** Units a wheel notch moves (60 units: 120 px at 1080p). */
	public static final float NOTCH = 60;
	/** The design px of a notch at 1080p (for screens that size in their own units). */
	public static final float NOTCH_DESIGN_PX = 120;
	/** The time constant of the ease to the target, in seconds (95 % there after about 100 ms). */
	public static final float TAU = 0.032F;
	/** A notch moves at most this share of the view's height. */
	public static final float MAX_SHARE = 0.8F;
	/** LWJGL 2's wheel per notch. */
	public static final int LWJGL2_NOTCH = 120;

	private WheelStep() {
	}

	/**
	 * Units a notch moves on a screen {@code screenUnitsTall} units tall: {@link #NOTCH_DESIGN_PX} of a 1080 px window, so a
	 * ninth of the window's height on every screen, at every size and scale (old and new Flint screens alike); {@link #NOTCH}
	 * without a screen.
	 */
	public static float notchFor(float screenUnitsTall) {
		return screenUnitsTall > 0 ? screenUnitsTall * NOTCH_DESIGN_PX / 1080.0F : NOTCH;
	}

	/** Whether {@code amount} (notches) is a fine delta: under one notch or not a whole number of them. */
	public static boolean fine(double amount) {
		double a = Math.abs(amount);
		return a > 0 && (a < 0.999 || Math.abs(a - Math.rint(a)) > 1.0E-3);
	}

	/**
	 * How far {@code amount} notches (positive: up) move the content, in units (positive: down the content), for a view
	 * {@code viewport} units tall that moves {@code notch} units a notch.
	 */
	public static float distance(double amount, float notch, float viewport) {
		float n = viewport > 0 ? Math.min(notch, viewport * MAX_SHARE) : notch;
		return (float) (-amount * n);
	}

	/**
	 * The wheel on {@code model}: {@code amount} notches of {@code notch} units in a view {@code viewport} tall, moved at once
	 * when {@code direct} (a fine delta, or motion off), else added to the target the view eases to (fast notches add up).
	 */
	public static void apply(ScrollModel model, double amount, float notch, float viewport, boolean direct) {
		float d = distance(amount, notch, viewport);
		if (direct) {
			model.scrollDirect(d);
		} else {
			model.scrollBy(d);
			// The first step of the ease on the wheel's own frame (review 12-22): the view moves as the notch lands.
			model.step(EVENT_LEAD);
		}
	}

	/** The share of the way to the target a notch moves the view on the frame it lands (then the clock's ease goes on). */
	public static final float EVENT_LEAD = 0.25F;

	/** The share of the way to the target the view covers in a frame of {@code seconds} (capped at 0.1 s). */
	public static float follow(float seconds) {
		float s = Math.clamp(seconds, 0.0F, 0.1F);
		return 1.0F - (float) Math.exp(-s / TAU);
	}

	/** 1.8.9: LWJGL 2's wheel ({@link #LWJGL2_NOTCH} a notch on Windows, macOS and Linux; less for a fine delta) in notches. */
	public static double fromLwjgl2(int dWheel) {
		return dWheel / (double) LWJGL2_NOTCH;
	}

	/**
	 * A list that scrolls by whole rows: the same distance a notch ({@code notch} units, see {@link #notchFor}, of rows {@code rowHeight} tall, at
	 * least one row), with fine deltas adding up until they make a row. One per list; no allocation.
	 */
	public static final class Rows {
		private float carry;

		/** The rows {@code amount} notches move (positive: down the list) when a notch is {@code notch} units. */
		public int rows(double amount, float rowHeight, float notch) {
			float perNotch = Math.max(1.0F, notch / Math.max(1.0F, rowHeight));
			if (!fine(amount)) {
				carry = 0;
				int whole = Math.round(perNotch);
				return (int) Math.round(-amount) * whole;
			}
			carry += (float) (-amount * perNotch);
			int r = (int) (carry + Math.copySign(1.0E-4F, carry));
			carry -= r;
			return r;
		}
	}
}

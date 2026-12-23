package com.flintclient.client.backdrop;

/**
 * How far the title's view has turned (degrees, 0..360, 0 = the approved title view), as the game's own title panorama turns:
 * {@link #DEG_PER_SEC} a second times the game's Panorama Speed, by the clock and never by frame count (a stall, a hidden
 * window or a breakpoint moves it at most {@link #MAX_STEP_S} worth), easing in from standstill over {@link #EASE_S} so it
 * never starts with a jerk. A click freezes it at once (the glide leaves from where it looks); a glide back, a world or a
 * fresh start puts it back to 0. Pure: primitives only, no allocation.
 */
final class LiveTurn {
	/** The game's own: 0.1 degree a tick, 20 ticks a second (one full turn in 3 minutes at Panorama Speed 1). */
	static final double DEG_PER_SEC = 2.0;
	/** The longest frame step counted, seconds. */
	static final double MAX_STEP_S = 0.1;
	/** From standstill to full speed, seconds (smoothstep on the speed, not on the angle). */
	static final double EASE_S = 2.5;
	/** Calls closer together than this are the same frame (paint can run several times a frame): the angle holds. */
	private static final long SAME_FRAME_NS = 500_000L;

	private double theta;
	/** Seconds of turning since the last start (drives the ease in). */
	private double running;
	private long lastNs;
	private boolean frozen;

	/** The angle now, degrees in [0, 360). */
	double theta() {
		return theta;
	}

	/**
	 * Moves the angle on to {@code nowNs}: {@code enabled} false (reduced motion, Animations off, not at the title) holds it
	 * where it is and the next start eases in again; {@code speed} is the game's Panorama Speed (1 by default, 0 stops).
	 * Returns the angle.
	 */
	double advance(long nowNs, boolean enabled, double speed) {
		long last = lastNs;
		if (last != 0 && nowNs - last >= 0 && nowNs - last < SAME_FRAME_NS) {
			return theta;
		}
		lastNs = nowNs;
		if (!enabled || frozen || speed <= 0 || last == 0) {
			if (!enabled || frozen || speed <= 0) {
				running = 0;
			}
			return theta;
		}
		double dt = Math.min(MAX_STEP_S, Math.max(0, (nowNs - last) / 1e9));
		double before = running;
		running = Math.min(EASE_S, running + dt);
		// The distance covered at the eased speed over this step: the integral of smoothstep, so the steps grow evenly.
		double covered = (rampIntegral(running) - rampIntegral(before)) * EASE_S;
		if (before + dt > EASE_S) {
			// Past the ease: the rest of the step at full speed.
			covered += before + dt - EASE_S;
		}
		theta = wrap(theta + covered * DEG_PER_SEC * speed);
		return theta;
	}

	/** ∫₀^(t/EASE_S) smoothstep(u) du, the eased share of the ease time covered by {@code t} seconds. */
	private static double rampIntegral(double t) {
		double u = Math.max(0, Math.min(1, t / EASE_S));
		// ∫ (3u² - 2u³) du = u³ - u⁴/2
		return u * u * u - u * u * u * u * 0.5;
	}

	/** A click: the angle stops at once where it is (the glide leaves from there). */
	void freeze() {
		frozen = true;
		running = 0;
	}

	/** The view turns again from where it is (eased in). */
	void resume() {
		frozen = false;
	}

	boolean frozen() {
		return frozen;
	}

	/** Back to the approved title view (after a glide back, a world, a fresh start): still, then eased in on resume. */
	void reset() {
		theta = 0;
		running = 0;
		lastNs = 0;
		frozen = false;
	}

	static double wrap(double deg) {
		double d = deg % 360.0;
		return d < 0 ? d + 360.0 : d;
	}
}

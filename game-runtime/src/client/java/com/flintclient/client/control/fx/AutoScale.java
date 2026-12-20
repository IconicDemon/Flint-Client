package com.flintclient.client.control.fx;

/**
 * Visual Polish's <b>Render quality: Auto</b>: how much larger than the window the world is drawn (1x, 1.5x or 2x), chosen
 * from the frame rate so it never costs the player frames below their target (Max Framerate, or the monitor's refresh when it
 * is unlimited or with VSync). Never 1.25x: shrunk by the area filter, its uneven 1.25-texel footprint softened block textures
 * below Minecraft's own picture even with Clarity (1.0.8, measured: 3-7% less texture detail than vanilla, while 1.5x with
 * Clarity matched it and 1x with Clarity was 10% crisper); the fixed 1.25x choice is still there for whoever picks it. Each
 * change remakes the world's target and changes how fine the picture is, so Auto changes as seldom as it can and never while
 * the player is looking around:
 * <ul>
 * <li>Down: within half a second of falling under the target, straight to the largest scale that the frame time says still holds
 * it (one change, not one per step); with the camera turning it waits for a calm moment, up to 1.5 s.</li>
 * <li>Up: only after five steady seconds with room to spare, at least 10 s after the last change, and only while the camera is
 * still (no up-step lands in the middle of a flick). With the graphics card's time known it goes straight to the largest scale
 * whose extra pixels fit in 80% of a frame at the target, so the climb is one change instead of three.</li>
 * <li>A scale that had to come back down isn't tried again for a while (10 s, doubling to 2 minutes), so it never hunts.</li>
 * </ul>
 * Platform-free; the render thread calls {@link #update} once per drawn world frame.
 */
public final class AutoScale {
	static final float[] STEPS = {1F, 1.5F, 2F};
	private static final long SECOND = 1_000_000_000L;
	/** Steady seconds with room before stepping up. */
	static final long UP_AFTER = 5 * SECOND;
	/** The least time between two changes upward (a change downward only waits {@link #DOWN_GAP}). */
	static final long MIN_DWELL = 10 * SECOND;
	private static final long DOWN_GAP = SECOND;
	/** Faster than this (degrees a second, yaw and pitch together) the camera is turning: no change lands then. */
	static final double TURNING = 45;
	/** How long the camera must have been still before a change upward. */
	private static final long CALM = SECOND * 2 / 5;
	/** How long a needed change downward waits for a calm camera at most. */
	private static final long DOWN_WAIT = SECOND * 3 / 2;

	private int level;
	private double emaMs = -1;
	private double gpuEmaMs = -1;
	private long lastChange = Long.MIN_VALUE / 2;
	private long belowSince = -1;
	private long aboveSince = -1;
	private int failedLevel = -1;
	private long blockedUntil;
	private long backoff = 10 * SECOND;
	private long heldSince = -1;
	private double fps;
	private int target;
	private float lastYaw = Float.NaN;
	private float lastPitch = Float.NaN;
	private long lastTurn = Long.MIN_VALUE / 2;
	/** The level Auto is heading for (-1: none), and whether the camera was calm, as of the last update. */
	private int heading = -1;
	private boolean calmNow = true;
	/** The last update's time. */
	private long lastNow;
	/** Steady room this long before a target for a larger scale is made ahead (the change itself comes at {@link #UP_AFTER}). */
	static final long PREPARE_AFTER = 3 * SECOND;

	/** As {@link #update(long, long, int, long)} without the graphics card's time (the frame rate alone decides). */
	public float update(long now, long frameNanos, int targetFps) {
		return update(now, frameNanos, targetFps, -1);
	}

	/** As {@link #update(long, long, int, long, float, float)} without the camera (taken as still). */
	public float update(long now, long frameNanos, int targetFps, long gpuNanos) {
		return update(now, frameNanos, targetFps, gpuNanos, Float.NaN, Float.NaN);
	}

	/**
	 * One drawn world frame: {@code frameNanos} since the last one, {@code targetFps} the frame rate to keep, {@code gpuNanos} the
	 * graphics card's time for the latest world pass it finished (-1: unknown), {@code yaw} and {@code pitch} the camera's
	 * (degrees; NaN: unknown). The scale to draw at. With a frame cap the frame rate sits at the cap whatever the room left, so
	 * the card's time decides when to step up: the larger scale's extra pixels must still fit in 80% of a frame at the target.
	 */
	public float update(long now, long frameNanos, int targetFps, long gpuNanos, float yaw, float pitch) {
		target = Math.max(30, targetFps);
		double ms = frameNanos / 1e6;
		look(now, ms, yaw, pitch);
		if (ms <= 0 || ms > 250) {
			return scale(); // a pause, a menu, a resize: not the world's frame time
		}
		emaMs = emaMs < 0 ? ms : emaMs + (ms - emaMs) * 0.08;
		if (gpuNanos > 0) {
			double g = gpuNanos / 1e6;
			gpuEmaMs = gpuEmaMs < 0 ? g : gpuEmaMs + (g - gpuEmaMs) * 0.08;
		}
		fps = 1000.0 / emaMs;
		boolean calm = now - lastTurn >= CALM;
		calmNow = calm;
		lastNow = now;
		if (fps < target * 0.97) {
			aboveSince = -1;
			heldSince = -1;
			if (belowSince < 0) {
				belowSince = now;
			}
			long below = now - belowSince;
			heading = level > 0 ? holdsTarget(level) : -1;
			if (level > 0 && below >= SECOND / 2 && (calm || below >= DOWN_WAIT) && now - lastChange >= DOWN_GAP) {
				int from = level;
				failedLevel = level;
				blockedUntil = now + backoff;
				backoff = Math.min(backoff * 2, 120 * SECOND);
				level = holdsTarget(level);
				step(from, now);
				belowSince = -1;
				heading = -1;
			}
			return scale();
		}
		belowSince = -1;
		if (heldSince < 0) {
			heldSince = now;
		} else if (now - heldSince >= 30 * SECOND) {
			backoff = 10 * SECOND; // steady for half a minute: a later failed step waits the shortest time again
		}
		int up = roomFor(now, 0.80);
		// The level already headed for (its target may be made ahead) is kept while it still fits with a little more slack, so a
		// card time hovering at a boundary never flips the plan (and the made-ahead target) between two scales.
		if (heading > level && heading != up && roomFor(now, 0.90) >= heading) {
			up = heading;
		}
		heading = up > level ? up : -1;
		if (up > level) {
			if (aboveSince < 0) {
				aboveSince = now;
			}
			if (now - aboveSince >= UP_AFTER && now - lastChange >= MIN_DWELL && calm) {
				int from = level;
				level = up;
				step(from, now);
				aboveSince = -1;
				heading = -1;
			}
		} else {
			aboveSince = -1;
		}
		return scale();
	}

	/** The camera's turn this frame: fast enough, and it counts as turning now. */
	private void look(long now, double ms, float yaw, float pitch) {
		if (Float.isNaN(yaw) || Float.isNaN(pitch)) {
			return;
		}
		if (!Float.isNaN(lastYaw) && ms > 0) {
			float dy = yaw - lastYaw;
			dy -= 360F * Math.round(dy / 360F);
			double deg = Math.abs(dy) + Math.abs(pitch - lastPitch);
			if (deg / (Math.min(ms, 250) / 1000.0) > TURNING) {
				lastTurn = now;
			}
		}
		lastYaw = yaw;
		lastPitch = pitch;
	}

	/** The largest level above this one that has room now ({@code share}: of a frame at the target the card may use), never one that just failed; this level if none. */
	private int roomFor(long now, double share) {
		int best = level;
		double cur = STEPS[level] * STEPS[level];
		for (int k = level + 1; k < STEPS.length; k++) {
			if (k >= failedLevel && failedLevel >= 0 && now < blockedUntil) {
				break;
			}
			double ratio = cur / (STEPS[k] * STEPS[k]);
			boolean room = gpuEmaMs > 0 ? gpuEmaMs / ratio <= 1000.0 / target * share : fps * ratio >= target * 1.05;
			if (!room) {
				break;
			}
			best = k;
			if (gpuEmaMs <= 0) {
				break; // the frame rate alone: one step at a time, it can't tell how far the card would go
			}
		}
		return best;
	}

	/** The largest level below {@code from} whose frame time (scaled by its pixels) still holds the target; 0 if none. */
	private int holdsTarget(int from) {
		double cur = STEPS[from] * STEPS[from];
		for (int k = from - 1; k > 0; k--) {
			double predicted = emaMs * (STEPS[k] * STEPS[k]) / cur;
			if (1000.0 / predicted >= target) {
				return k;
			}
		}
		return 0;
	}

	/** Logs a change, so a QA run can line the frame times up with it. */
	private void step(int from, long now) {
		lastChange = now;
		com.flintclient.client.FlintLog.LOGGER.info(String.format(java.util.Locale.ROOT, "Flint Visual Polish: Auto %.2fx -> %.2fx (fps %.0f, target %d, card %.2f ms, at %d)",
			STEPS[from], STEPS[level], fps, target, gpuEmaMs, System.currentTimeMillis()));
	}

	/**
	 * The scale Auto is about to change to (its target can be made ahead, on this calm frame), else the scale now. Never the scale
	 * of a change that waits for the camera to settle: the target is made only while the view is still.
	 */
	public float upcoming() {
		if (heading < 0 || heading == level || !calmNow) {
			return STEPS[level];
		}
		// Up: only once the room has held a while (a frame rate hovering at the target never has a target made for nothing).
		if (heading > level && (aboveSince < 0 || lastNow - aboveSince < PREPARE_AFTER)) {
			return STEPS[level];
		}
		return STEPS[heading];
	}

	/** The scale chosen now. */
	public float scale() {
		return STEPS[level];
	}

	/** Back to the window's size (Auto turned off or on again). */
	public void reset() {
		level = 0;
		emaMs = -1;
		gpuEmaMs = -1;
		belowSince = -1;
		aboveSince = -1;
		failedLevel = -1;
		backoff = 10 * SECOND;
		heldSince = -1;
		lastYaw = Float.NaN;
		lastPitch = Float.NaN;
		lastTurn = Long.MIN_VALUE / 2;
		heading = -1;
		calmNow = true;
	}

	/**
	 * The frame rate to keep: the Max Framerate when the player set one (below VSync's refresh with VSync on), otherwise the
	 * monitor's refresh up to 144 (a 200 Hz monitor would leave no room to draw the world larger at all).
	 */
	public static int target(int framerateLimit, boolean vsync, int refreshRate) {
		int refresh = refreshRate > 0 ? refreshRate : 60;
		if (framerateLimit < 260) {
			return vsync ? Math.min(framerateLimit, refresh) : framerateLimit;
		}
		return Math.min(refresh, 144);
	}

	/** QA: the state now. */
	public String describe() {
		return String.format(java.util.Locale.ROOT, "scale=%.2f fps=%.0f target=%d gpu=%.2fms", scale(), fps, target, gpuEmaMs);
	}
}

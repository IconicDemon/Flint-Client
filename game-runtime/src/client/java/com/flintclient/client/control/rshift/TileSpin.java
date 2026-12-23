package com.flintclient.client.control.rshift;

/**
 * The turn of Home's Cosmetics card player: a slow, even turn (one turn in {@link #TURN_SECONDS}) by the clock, so the frame
 * rate never changes its speed; a horizontal drag turns it by hand, and on release it keeps a little of the drag's speed,
 * easing out; {@link #RESUME_SECONDS} after the release the slow turn eases back in (no snap). A press that never moves past
 * {@link #CLICK_SLOP} units is a click. Under reduced motion it stands still, but a drag still turns it. Pure: no game, no
 * screen; times in nanoseconds on any monotonic clock.
 */
final class TileSpin {
	/** One whole turn, seconds. */
	static final float TURN_SECONDS = 9.0F;
	/** The slow turn's speed, degrees a second. */
	static final float SPIN_SPEED = 360.0F / TURN_SECONDS;
	/** How far the pointer may move (units) and still be a click. */
	static final float CLICK_SLOP = 3.0F;
	/** Degrees per unit dragged at least (the card's width turns it once, see {@link #drag}). */
	static final float MIN_DEG_PER_UNIT = 1.2F;
	/** After a release, how long it rests before the slow turn comes back, seconds. */
	static final float RESUME_SECONDS = 2.0F;
	/** How long the slow turn takes to come back to full speed, seconds. */
	static final float EASE_IN_SECONDS = 1.2F;
	/** How fast the drag's speed fades after a release (time constant, seconds). */
	static final float MOMENTUM_TAU = 0.35F;
	/** The fastest a release can throw it, degrees a second. */
	static final float MAX_THROW = 720.0F;
	/** A release this long after the last move throws nothing (the pointer had stopped). */
	static final long STILL_NANOS = 90_000_000L;
	/** The longest step one frame may take (a stall never jumps it). */
	static final float MAX_STEP = 0.1F;

	private float yaw;
	private long last;
	private boolean pressed;
	private boolean dragging;
	private float pressX;
	private float yawAtPress;
	private float lastX;
	private long lastMove;
	private float velocity;
	private float throwSpeed;
	/** When the last release was (0: never; the slow turn runs at full speed). */
	private long releasedAt;

	TileSpin(float startYaw) {
		yaw = startYaw;
	}

	/** The yaw for a frame at {@code now}, the clock moved on since the last frame (degrees, 0 to 360). */
	float yaw(long now, boolean reduced) {
		float dt = last == 0 ? 0 : Math.max(0, Math.min(MAX_STEP, (now - last) / 1e9F));
		last = now;
		if (!pressed) {
			if (reduced) {
				throwSpeed = 0;
			} else {
				yaw += (throwSpeed + SPIN_SPEED * spinWeight(now)) * dt;
				throwSpeed *= (float) Math.exp(-dt / MOMENTUM_TAU);
				if (Math.abs(throwSpeed) < 2.0F) {
					throwSpeed = 0;
				}
			}
		}
		yaw = wrap(yaw);
		return yaw;
	}

	/** How much of the slow turn runs now: 0 while held and for {@link #RESUME_SECONDS} after, then easing up to 1. */
	float spinWeight(long now) {
		if (pressed) {
			return 0;
		}
		if (releasedAt == 0) {
			return 1;
		}
		float t = ((now - releasedAt) / 1e9F - RESUME_SECONDS) / EASE_IN_SECONDS;
		if (t <= 0) {
			return 0;
		}
		if (t >= 1) {
			return 1;
		}
		return t * t * (3 - 2 * t);
	}

	/** The pointer went down on the card at {@code x} (units): it holds still under the pointer. */
	void press(float x, long now) {
		pressed = true;
		dragging = false;
		pressX = x;
		lastX = x;
		lastMove = now;
		yawAtPress = yaw;
		velocity = 0;
		throwSpeed = 0;
	}

	/** The pointer moved to {@code x} while held; {@code width} the card's width (units). */
	void drag(float x, float width, long now) {
		if (!pressed) {
			return;
		}
		if (!dragging && Math.abs(x - pressX) > CLICK_SLOP) {
			dragging = true;
		}
		float perUnit = Math.max(MIN_DEG_PER_UNIT, 360.0F / Math.max(1, width));
		if (dragging) {
			float before = yaw;
			yaw = wrap(yawAtPress - (x - pressX) * perUnit);
			float dt = (now - lastMove) / 1e9F;
			if (dt > 0) {
				float step = wrapSigned(yaw - before) / dt;
				// Smoothed, so one jittery frame never throws it.
				velocity = velocity == 0 ? step : velocity * 0.4F + step * 0.6F;
			}
		}
		if (x != lastX) {
			lastX = x;
			lastMove = now;
		}
	}

	/** The pointer was released; true when this was a click (it never moved past {@link #CLICK_SLOP}). */
	boolean release(long now) {
		boolean click = pressed && !dragging;
		if (pressed) {
			releasedAt = now == 0 ? 1 : now;
			throwSpeed = dragging && now - lastMove < STILL_NANOS ? Math.max(-MAX_THROW, Math.min(MAX_THROW, velocity)) : 0;
		}
		pressed = false;
		dragging = false;
		velocity = 0;
		return click;
	}

	/** Whether the pointer is turning it by hand right now. */
	boolean dragging() {
		return dragging;
	}

	static float wrap(float deg) {
		float r = deg % 360.0F;
		return r < 0 ? r + 360.0F : r;
	}

	static float wrapSigned(float deg) {
		float r = wrap(deg);
		return r > 180.0F ? r - 360.0F : r;
	}
}

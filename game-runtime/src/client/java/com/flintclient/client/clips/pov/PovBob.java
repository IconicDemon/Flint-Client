package com.flintclient.client.clips.pov;

/**
 * The view bobbing and the first-person hand's sway of a watched player, rebuilt from its recorded ticks with vanilla's own
 * per-tick rules (a recorded copy isn't ticked, so Minecraft's walk distance, bob and arm lag stayed still: the POV camera
 * glided where the player's view bobbed with each step, and the hand stayed glued to the view when turning).
 *
 * <p>Vanilla, per tick: walk distance += horizontal move * 0.6; bob += (on ground and not swimming ? min(0.1, horizontal
 * speed) : 0 - bob) * 0.4; arm yaw/pitch += (view - arm) * 0.5. Platform-free; the line's viewer writes the values into the
 * camera's player and the hand's player each frame, at the replay's moment inside its tick.
 */
public final class PovBob {
	private float walkO;
	private float walk;
	private float bobO;
	private float bob;
	private float xBobO;
	private float xBob;
	private float yBobO;
	private float yBob;
	private int at = -1;

	/** Steps to tick {@code to} (one step per tick forward; a seek replays the ticks just before it). */
	public void advance(PovTimeline.Actor a, int to) {
		if (to < 0 || to == at) {
			return;
		}
		if (at >= 0 && to > at && to - at <= 4) {
			for (int t = at + 1; t <= to; t++) {
				step(a, t);
			}
		} else {
			int from = Math.max(0, to - 20);
			reset(a, from);
			for (int t = from + 1; t <= to; t++) {
				step(a, t);
			}
		}
		at = to;
	}

	private void reset(PovTimeline.Actor a, int t) {
		walkO = walk = 0;
		bobO = bob = 0;
		xBobO = xBob = a.presentAt(t) ? a.pitch(t) : 0;
		yBobO = yBob = a.presentAt(t) ? a.yaw(t) : 0;
	}

	private void step(PovTimeline.Actor a, int t) {
		if (!a.presentAt(t) || !a.presentAt(t - 1)) {
			reset(a, t);
			return;
		}
		double dx = a.x(t) - a.x(t - 1);
		double dz = a.z(t) - a.z(t - 1);
		float h = (float) Math.sqrt(dx * dx + dz * dz);
		if (h > 4) {
			h = 0; // a teleport, not a step
		}
		walkO = walk;
		walk += h * 0.6F;
		int flags = a.flags(t);
		boolean ground = (flags & PovTimeline.ON_GROUND) != 0;
		boolean swimming = (flags & PovTimeline.SWIMMING) != 0;
		bobO = bob;
		float target = ground && !swimming ? Math.min(0.1F, h) : 0F;
		bob += (target - bob) * 0.4F;
		xBobO = xBob;
		yBobO = yBob;
		xBob += (a.pitch(t) - xBob) * 0.5F;
		yBob += wrap(a.yaw(t) - yBob) * 0.5F;
	}

	/** The walk distance at the replay's moment {@code f} (0..1) inside the current tick. */
	public float walk(float f) {
		return walkO + (walk - walkO) * f;
	}

	public float bob(float f) {
		return bobO + (bob - bobO) * f;
	}

	public float xBob(float f) {
		return xBobO + (xBob - xBobO) * f;
	}

	/** The arm's yaw at {@code f}, in the same turn as {@code viewYaw} (the hand's sway is the difference of the two). */
	public float yBob(float f, float viewYaw) {
		float y = yBobO + wrap(yBob - yBobO) * f;
		return viewYaw - wrap(viewYaw - y);
	}

	private static float wrap(float d) {
		d %= 360F;
		if (d >= 180F) {
			d -= 360F;
		} else if (d < -180F) {
			d += 360F;
		}
		return d;
	}
}

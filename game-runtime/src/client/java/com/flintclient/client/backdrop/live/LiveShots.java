package com.flintclient.client.backdrop.live;

/**
 * Where the camera rests for each menu, and how it travels between them. Flint's glide is a crane move: 700 to 900 ms,
 * ease-in-out (it leaves gently, carries through the middle, and settles softly), on an arc that rises and bows sideways
 * instead of a straight line, with the view turning a little ahead of the travel, as an operator looks before moving. Every
 * resting view keeps its middle third calm for the centred menu. Platform-free and pure.
 */
public final class LiveShots {
	/** The menus that have their own view. */
	public enum Spot {
		TITLE,
		SINGLEPLAYER,
		MULTIPLAYER,
		SETTINGS,
		STORE,
		JOIN
	}

	/** The shortest and longest glide, ms. */
	public static final long MIN_MS = 700;
	public static final long MAX_MS = 900;
	/** A yaw turn of more than this many degrees (only a glide from the title's turned view: the menus' own places are at most 83 apart) may take up to MAX_TURN_MS. */
	static final double BIG_TURN = 90;
	public static final long MAX_TURN_MS = 1300;

	private LiveShots() {
	}

	/** The resting camera for {@code spot}. */
	public static LiveRenderer.Camera of(Spot spot) {
		LiveRenderer.Camera c = new LiveRenderer.Camera();
		return switch (spot) {
			// Low on the south shore across the lake: the lit camp in the right third, calm water in the middle, the range ahead.
			case TITLE -> ev(c.set(105.0F, 24.4F, 134.0F, 11.0F, -3.0F, 63.0F, 40.0F), 1.12F);
			// Up to the fire, the cabin's lit front behind it (its roof in the frame).
			case SINGLEPLAYER -> ev(c.set(135.2F, 23.7F, 118.6F, 28.0F, -2.0F, 50.0F, 10.0F), 0.98F);
			// Standing on the jetty, looking across it: its end lantern in the left third, the watchtower over the water in the right.
			case MULTIPLAYER -> ev(c.set(122.3F, 23.4F, 111.0F, -55.0F, 5.0F, 46.0F, 50.0F), 1.1F);
			// Under the watchtower on the far shore, looking up: the tower and its lit deck in the left third against the dusk sky.
			case SETTINGS -> ev(c.set(94.0F, 22.8F, 79.0F, -6.0F, 20.0F, 64.0F, 20.0F), 1.2F);
			// Wide on the camp: the market stall in the left third, the cabin's porch in the right, the path between them.
			case STORE -> ev(c.set(132.0F, 25.5F, 118.0F, -2.0F, -9.0F, 64.0F, 15.0F), 0.93F);
			// Joining: in toward the cabin's lit door over the fire, its log seats either side.
			case JOIN -> ev(c.set(140.5F, 24.3F, 116.5F, -2.0F, -5.0F, 46.0F, 13.0F), 0.72F);
		};
	}

	private static LiveRenderer.Camera ev(LiveRenderer.Camera c, float ev) {
		c.ev = ev;
		return c;
	}

	/** Milliseconds a move takes: longer for longer trips, 700 to 900. */
	public static long duration(LiveRenderer.Camera from, LiveRenderer.Camera to) {
		float dx = to.x - from.x;
		float dy = to.y - from.y;
		float dz = to.z - from.z;
		double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
		double turn = Math.abs(wrap(to.yaw - from.yaw)) + Math.abs(to.pitch - from.pitch);
		double yawTurn = Math.abs(wrap(to.yaw - from.yaw));
		if (yawTurn > BIG_TURN) {
			// From the title's turning view the camera may face away from the next place: a longer glide so the turn never
			// whips (about 180 degrees a second at most).
			return (long) Math.max(MIN_MS, Math.min(MAX_TURN_MS, 680 + d * 3.0 + yawTurn * 2.2));
		}
		return (long) Math.max(MIN_MS, Math.min(MAX_MS, 680 + d * 3.0 + turn * 0.8));
	}

	/** The camera {@code t} (0..1) of the way from {@code a} to {@code b}, into {@code out}. */
	public static LiveRenderer.Camera between(LiveRenderer.Camera a, LiveRenderer.Camera b, float t, LiveRenderer.Camera out) {
		t = Math.max(0, Math.min(1, t));
		float e = ease(t);
		// The view leads the travel a little (it reaches its new heading at about 90% of the move).
		float look = ease(Math.min(1, t * 1.1F));
		float dx = b.x - a.x;
		float dy = b.y - a.y;
		float dz = b.z - a.z;
		float flat = (float) Math.sqrt(dx * dx + dz * dz);
		float dist = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
		// The crane arc: up through the middle of the move, and bowed to the right of the travel, both largest mid-way.
		float arc = (float) Math.sin(e * Math.PI);
		float lift = arc * Math.min(3.2F, dist * 0.09F);
		float bow = flat < 1e-3F ? 0 : arc * Math.min(2.6F, flat * 0.07F);
		float sx = flat < 1e-3F ? 0 : -dz / flat;
		float sz = flat < 1e-3F ? 0 : dx / flat;
		out.x = a.x + dx * e + sx * bow;
		out.y = a.y + dy * e + lift;
		out.z = a.z + dz * e + sz * bow;
		out.yaw = a.yaw + wrap(b.yaw - a.yaw) * look;
		// Tilting down a touch while the crane rises keeps the subject in the frame.
		out.pitch = a.pitch + (b.pitch - a.pitch) * look - arc * Math.min(3.0F, dist * 0.05F);
		out.fov = a.fov + (b.fov - a.fov) * e;
		out.ev = a.ev + (b.ev - a.ev) * e;
		out.focus = a.focus <= 0 || b.focus <= 0 ? (e < 0.5F ? a.focus : b.focus) : a.focus + (b.focus - a.focus) * e;
		return out;
	}

	/**
	 * Flint's curve: a quintic ease-in-out (zero speed and zero acceleration at both ends) on time bent so the second half is
	 * longer: a gentle start, a carried middle, a soft settle.
	 */
	public static float ease(float t) {
		float u = 1 - (float) Math.pow(1 - t, 1.3);
		return u * u * u * (u * (u * 6 - 15) + 10);
	}

	static float wrap(float deg) {
		float d = deg % 360;
		if (d > 180) {
			d -= 360;
		}
		if (d < -180) {
			d += 360;
		}
		return d;
	}
}

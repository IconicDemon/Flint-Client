package com.flintclient.client.control.feature;

/**
 * Particle Changer's Always sharpness and Always crits: the extra hit particles wait for the server to confirm the hit. Your
 * swing only notes the target; the particles come when the server's hurt for that same entity arrives soon after. So a swing
 * at a hologram, an NPC, an entity that can't be hurt right now or a miss shows nothing, as Minecraft's own particles would. No
 * Minecraft classes, one pending hit, no allocation.
 */
public final class HitConfirm {
	/** How long after your swing the server's hurt still counts as that hit's. */
	public static final long WINDOW_MS = 600;
	/** {@link #landed}: enchanted hit particles. */
	public static final int SHARPNESS = 1;
	/** {@link #landed}: critical hit particles. */
	public static final int CRIT = 2;

	private boolean pending;
	private int target;
	private long at;
	private int extras;

	/** You swung at entity {@code target} at {@code now} (ms); {@code extras}: which particles a landed hit shows (0: none). */
	public void swung(int target, long now, int extras) {
		if (extras == 0) {
			reset();
			return;
		}
		this.pending = true;
		this.target = target;
		this.at = now;
		this.extras = extras;
	}

	/** The server hurt entity {@code entity} at {@code now}: the particles to show for it ({@link #SHARPNESS}, {@link #CRIT}), or 0. */
	public int landed(int entity, long now) {
		if (!pending || entity != target) {
			return 0;
		}
		int shown = now - at <= WINDOW_MS && now >= at ? extras : 0;
		reset();
		return shown;
	}

	/** Forgets a pending hit (a world change). */
	public void reset() {
		pending = false;
		extras = 0;
	}
}

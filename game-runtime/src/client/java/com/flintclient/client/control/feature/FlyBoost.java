package com.flintclient.client.control.feature;

/**
 * Toggle Sprint's Fly boost: while you sprint in creative or spectator flight, the flying speed is the game's own times the
 * amount; once you stop, the game's own comes back. The game's speed is read again whenever it isn't the one this set (the server
 * or a game mode change gave a new one), so a boosted speed is never mistaken for the game's, and never left behind. Each line
 * reads and writes the player's flying speed each tick through {@link #speed}. Pure Java.
 */
public final class FlyBoost {
	/** The game's own flying speed while boosting, and the boosted one this set; -1 while not boosting. */
	private float base = -1;
	private float set = -1;

	/**
	 * The flying speed to give the player now, from the one it has ({@code current}), whether to boost and by how much; NaN to
	 * leave it as it is.
	 */
	public float speed(float current, boolean boost, float amount) {
		if (boost) {
			if (set < 0 || current != set) {
				base = current;
			}
			set = base * Math.max(1, amount);
			return set;
		}
		if (set < 0) {
			return Float.NaN;
		}
		float back = current == set ? base : current;
		forget();
		return back;
	}

	/** Whether a boost is applied now. */
	public boolean boosting() {
		return set >= 0;
	}

	/** The player is gone (a new world, a respawn): nothing of theirs to put back. */
	public void forget() {
		base = -1;
		set = -1;
	}
}

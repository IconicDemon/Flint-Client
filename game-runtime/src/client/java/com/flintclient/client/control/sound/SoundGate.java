package com.flintclient.client.control.sound;

/**
 * Keeps the open and close sounds from doubling: the same cue again within {@value #QUIET_MILLIS} ms of the last one that
 * played (one opening reported twice) doesn't play. The other cue always plays: a close right after an open, or an open
 * right after a close (the menu turned round mid-fade, or opened again the moment it had gone), is something the player
 * did, and holding it back left the menu closing or opening in silence. Only cues that played count. Pure and
 * allocation-free.
 */
public final class SoundGate {
	public static final long QUIET_MILLIS = 150;

	private long lastPlayed;
	private boolean played;
	private boolean lastOpen;

	/**
	 * Whether a cue may play at {@code nowMillis} ({@code open}: the open cue, otherwise the close cue); when it may, that is
	 * remembered as the last one.
	 */
	public boolean allow(boolean open, long nowMillis) {
		if (played && open == lastOpen && nowMillis - lastPlayed < QUIET_MILLIS && nowMillis >= lastPlayed) {
			return false;
		}
		played = true;
		lastOpen = open;
		lastPlayed = nowMillis;
		return true;
	}

	/** Forgets the last cue (tests). */
	void reset() {
		played = false;
		lastOpen = false;
		lastPlayed = 0;
	}
}

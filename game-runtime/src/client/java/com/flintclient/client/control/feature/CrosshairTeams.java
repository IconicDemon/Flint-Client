package com.flintclient.client.control.feature;

import org.jspecify.annotations.Nullable;

/**
 * Crosshair's "Color ally or enemy": on a player, the server's own scoreboard teams say who is with you. Both of you on a team:
 * the same team is an ally, any other an enemy. Either of you on none (most servers, lobbies): neither, and the other highlights
 * apply. No Minecraft classes: each line passes its own team objects.
 */
public final class CrosshairTeams {
	/** Neither: no team colour. */
	public static final int NONE = 0;
	public static final int ALLY = 1;
	public static final int ENEMY = 2;

	private CrosshairTeams() {
	}

	/** {@link #ALLY}, {@link #ENEMY} or {@link #NONE} for your team {@code mine} and the target's {@code theirs} (null: no team). */
	public static int side(@Nullable Object mine, @Nullable Object theirs) {
		if (mine == null || theirs == null) {
			return NONE;
		}
		return mine == theirs || mine.equals(theirs) ? ALLY : ENEMY;
	}
}

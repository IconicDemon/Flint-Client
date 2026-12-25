package com.flintclient.client.control.rshift;

import org.jspecify.annotations.Nullable;

/**
 * A screen the Right Shift window opens from that Right Shift leaves altogether: the HUD page, which was itself opened over
 * the game (or a game screen). Closing the window with Right Shift shows {@link #returnTo()}; Escape and Close show the
 * page again.
 */
public interface MenuParent {
	/** The engine's screen the page was opened over (null: the game). */
	@Nullable Object returnTo();

	/**
	 * Whether {@code screen} (an engine screen, or null for the game) is one of Flint's menu screens: the HUD page, the window,
	 * Daily Rewards or one of Flint's windows (Social, Cosmetics, the Library...). Moving between two of them is moving within
	 * the menu, so it clicks instead of playing the open or close sound (control.sound.MenuSounds).
	 */
	static boolean menu(@Nullable Object screen) {
		return screen instanceof HudPageScreen || screen instanceof ClassicHudScreen || screen instanceof ModMenuScreen || screen instanceof WindowScreen
			|| screen instanceof DailyRewardsScreen;
	}
}

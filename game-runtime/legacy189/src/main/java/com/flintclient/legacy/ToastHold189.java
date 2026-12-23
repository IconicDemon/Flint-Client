package com.flintclient.legacy;

import com.flintclient.client.platform.HostScreen;
import com.flintclient.client.ui.kit.KitScreen;

/**
 * Minecraft 1.8.9's achievement pop-up (and its tutorial hint, "Press 'E' to open your inventory") behind Flint's screens: while
 * one is open (a kit screen: the Right Shift menu, Friends, the Store, the Library, the HUD page, Flint's pause screen...), the
 * pop-up isn't drawn over its top-right controls (the profile button, Esc and X) and its time stands still
 * ({@code mixin.ToastHold189Mixin}); it carries on once the screen closes, an achievement still showing for its full three
 * seconds. Flint Friends' notices ({@link FriendNotices189}) keep showing, and don't make room for a pop-up held back. The
 * same rule as the newer lines' toasts ({@code Mc263Toasts.held}). Render thread.
 */
public final class ToastHold189 {
	private ToastHold189() {
	}

	/**
	 * Whether the pop-up is held back now: a Flint screen is what the game shows, Minecraft's pause menu with Flint's parts is open
	 * ({@link #pauseWithStrip}), or one of Flint's own notes is up ({@link FriendNotices189#noteUp}: the pop-up follows it rather
	 * than stacking over it in another look).
	 */
	public static boolean held() {
		return HostScreen.current() instanceof KitScreen || pauseWithStrip() || FriendNotices189.noteUp();
	}

	/** Whether Flint's own cards wait too: a Flint dialog or sheet is open ({@link KitScreen#holdsToasts}, audit C42). */
	public static boolean modal() {
		return HostScreen.current() instanceof KitScreen screen && screen.holdsToasts() || pauseWithStrip();
	}

	/**
	 * Whether Minecraft's pause menu with Flint's parts on it (the strip, the Friends card) is open: the cards wait there too and
	 * show once the game is back (fit review 12-22, as on the newer lines: they covered the menu's title and the Friends card).
	 */
	private static boolean pauseWithStrip() {
		Object screen = HostScreen.current();
		return screen != null && screen.getClass() == net.minecraft.client.gui.screen.menu.GameMenuScreen.class
			&& !com.flintclient.client.platform.PauseHost.vanillaChosen();
	}
}

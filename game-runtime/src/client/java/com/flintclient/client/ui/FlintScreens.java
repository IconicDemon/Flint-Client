package com.flintclient.client.ui;

import com.flintclient.client.control.rshift.FlintCosmeticsScreen;
import com.flintclient.client.platform.MenuHost;
import org.jspecify.annotations.Nullable;

/**
 * The one way in to Flint's Store and Cosmetics screens, for the pause screen, the Right Shift menu, the title screen and the
 * screens themselves: each opens over {@code parent} (the screen it goes back to; none: back to the game). Render thread.
 */
public final class FlintScreens {
	private FlintScreens() {
	}

	/** The Flint Store: Home, Partners, the kinds, an item's page, buying with Merit. */
	public static void openStore(@Nullable Object parent) {
		MenuHost.show(FlintCosmeticsScreen.store(parent));
	}

	/** Cosmetics: what the account owns, a tab for each kind, a click wears it. */
	public static void openCosmetics(@Nullable Object parent) {
		MenuHost.show(new FlintCosmeticsScreen(parent));
	}

	/** Friends on its Requests over the game: the menu key pressed while a friend request's toast says "Press Right Shift to answer". */
	public static void openFriendRequests() {
		MenuHost.show(com.flintclient.client.control.rshift.FlintFriendsScreen.requests(null));
	}

	/** The Flint Store over the game (back to the game when it closes). */
	public static void openStore() {
		openStore(null);
	}

	/** Cosmetics over the game. */
	public static void openCosmetics() {
		openCosmetics(null);
	}
}

package com.flintclient.client.control.rshift;

import com.flintclient.client.control.LookChoice;
import org.jspecify.annotations.Nullable;

/**
 * The one way every line picks which Right Shift menu opens (1.9.1 "New vs Old"): the New UI is the Flint menu
 * ({@link FlintMenu}: Home, Mods, Settings, the HUD editor a tab away); the Old UI is the 1.0.8 menu, the HUD page over the
 * game ({@link ClassicHudScreen}: the logo, EDIT FLINT MODS, HUDS and the shortcut tiles) and its window
 * ({@link ModMenuScreen}: the Mod Menu grid, each mod's page, the settings tabs, Profiles, Theme, Waypoints). The pick is
 * {@link LookChoice.Part#RSHIFT}, read once per launch. Both menus read and write the same settings store, so a setting
 * changed in either is the same setting in the other. The Right Shift key, the title screen's Mods button, the pause menu's
 * Flint entry and every "open Flint" call come through here.
 */
public final class RightShiftMenu {
	/** Which screen opens. */
	public enum Kind {
		/** The 1.0.9 Flint menu. */
		NEW_MENU,
		/** The 1.0.8 HUD page over the game (its EDIT FLINT MODS opens {@link #OLD_WINDOW}). */
		OLD_HUD_PAGE,
		/** The 1.0.8 window (the Mod Menu grid and the settings tabs). */
		OLD_WINDOW
	}

	private RightShiftMenu() {
	}

	/** Whether the player picked the Old Right Shift menu for this launch. */
	public static boolean old() {
		return LookChoice.isOld(LookChoice.Part.RSHIFT);
	}

	/**
	 * Which screen opens. Pure; tests use it. {@code overGame}: opened by the menu key straight over a world (no screen it
	 * returns to); {@code hudPage}: the HUD page can open there (a world, and the HUD editor on this session).
	 */
	public static Kind pick(boolean old, boolean overGame, boolean hudPage) {
		if (!old) {
			return Kind.NEW_MENU;
		}
		return overGame && hudPage ? Kind.OLD_HUD_PAGE : Kind.OLD_WINDOW;
	}

	/** The screen to show for the menu key over a world ({@code hudPage}: as {@link #pick}). */
	public static Object overGame(boolean hudPage) {
		return create(pick(old(), true, hudPage), null);
	}

	/** The menu's window over {@code parent} (the title screen, the pause menu, the HUD page), which closing it returns to. */
	public static Object window(@Nullable Object parent) {
		return create(pick(old(), false, false), parent);
	}

	private static Object create(Kind kind, @Nullable Object parent) {
		return switch (kind) {
			case NEW_MENU -> new FlintMenu(parent);
			case OLD_HUD_PAGE -> new ClassicHudScreen(parent);
			case OLD_WINDOW -> new ModMenuScreen(parent);
		};
	}

	/**
	 * QA only (tour {@code call}): what the Library tile does on the Old HUD page shown now, for launches without the app's
	 * Library link (the tile shows MC Settings there). Nothing when the Old HUD page isn't the screen.
	 */
	public static void qaOpenLibrary() {
		if (com.flintclient.client.platform.HostScreen.current() instanceof ClassicHudScreen page) {
			page.openScreen(ClassicHudPage.libraryScreen(page));
		}
	}

	// The Old window's panel over a live game, in window pixels, as last painted (ModMenuWindow), and when.
	private static volatile int panelX0;
	private static volatile int panelY0;
	private static volatile int panelX1;
	private static volatile int panelY1;
	private static volatile long panelAt;

	/** From the Old window's paint over a live game: where its panel is (window pixels). Render thread. */
	static void oldPanel(int x0, int y0, int x1, int y1) {
		panelX0 = x0;
		panelY0 = y0;
		panelX1 = x1;
		panelY1 = y1;
		panelAt = com.flintclient.client.platform.Clock.millis();
	}

	/**
	 * Whether a HUD mod's box ({@code x, y, w, h} in GUI units, {@code pxPerGui} window pixels each) lies under the Old window's
	 * panel now: the HUD leaves it out, so no mod shows through the glass (the 1.0.9 rule, "Right Shift covers the HUD"); mods
	 * beside the window still show, as the live preview. False whenever the Old window isn't the screen.
	 */
	public static boolean underOldPanel(float x, float y, float w, float h, float pxPerGui) {
		if (!(com.flintclient.client.platform.HostScreen.current() instanceof ModMenuScreen)
			|| com.flintclient.client.platform.Clock.millis() - panelAt > 250) {
			return false;
		}
		float x0 = x * pxPerGui;
		float y0 = y * pxPerGui;
		float x1 = (x + w) * pxPerGui;
		float y1 = (y + h) * pxPerGui;
		return x0 < panelX1 && x1 > panelX0 && y0 < panelY1 && y1 > panelY0;
	}

	/** Whether {@code screen} is either menu's window (so opening again does nothing). */
	public static boolean isWindow(@Nullable Object screen) {
		return screen instanceof FlintMenu || screen instanceof ModMenuScreen;
	}

	/** Whether {@code screen} is a Right Shift screen the HUD is drawn under by Flint itself (either HUD page, either menu). */
	public static boolean isHudPage(@Nullable Object screen) {
		return screen instanceof HudPageScreen || screen instanceof ClassicHudScreen;
	}
}

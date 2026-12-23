package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.control.store.ControlSettings;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.platform.MenuHost;

/**
 * Theme › Appearance › Glass ({@link GameOptions#MENU_GLASS}) for the kit's screens over the game: while a {@link DsScreen}
 * draws in a world with Glass on, the surface roles ({@link DsTheme#RAIL}, {@link DsTheme#BG}, the surface ladder and
 * {@link DsTheme#WELL}) are the theme's own colours made see-through, the dim over the game is lighter, and the menu blur is at
 * least {@link #MIN_BLUR}, so every panel, tile, rail and the top bar is frosted glass over the blurred game with no screen
 * code of its own. Flat: one fill and the 1 px neutral edge the surface already has; no glow, no coloured edge, no sheen, no
 * gradient, and no drop shadow ({@link DsPaint#elevation} draws none on glass). Popovers, dialogs, sheets and toasts stay solid
 * ({@link DsTheme#solid}). With Glass off nothing changes. Platform-free. Render thread.
 */
public final class DsGlass {
	/** The weakest menu blur under glass (General › Menu blur strength above it wins): the scene keeps no detail behind it. */
	public static final int MIN_BLUR = 7;

	private DsGlass() {
	}

	/** Whether the player turned Glass on (Theme › Appearance › Glass). */
	public static boolean wanted() {
		try {
			return ControlState.settings().gameBool(GameOptions.MENU_GLASS);
		} catch (RuntimeException | LinkageError e) {
			return false;
		}
	}

	/**
	 * The menu blur strength to ask for: {@code strength} (General › Menu blur strength), at least {@link #MIN_BLUR} with Glass
	 * on; 0 (blur off) stays off.
	 */
	public static int blur(int strength) {
		return strength > 0 && wanted() ? Math.max(strength, MIN_BLUR) : strength;
	}

	/** Whether the game behind a menu is blurred now (Blur behind menus on, and this game can blur). */
	static boolean blurred() {
		try {
			ControlSettings settings = ControlState.settings();
			return settings.transitionBlur() && settings.game(GameOptions.MENU_BLUR) > 0 && MenuHost.menuBlurOn() && !Frame.silent();
		} catch (RuntimeException | LinkageError e) {
			return false;
		}
	}
}

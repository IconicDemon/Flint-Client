package com.flintclient.client.control.feature;

import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.VisualMods.MenuBlur;
import java.lang.ref.WeakReference;

/**
 * Menu Blur's fade-in and its list of menus never blurred, the same on every line: each line asks with the screen it blurs behind
 * and, once per screen, the screen's class name and title. The fade runs from when the blur starts after the game was last shown
 * without it (going from one menu to the next keeps it whole); the answer for a screen is kept until the screen or the list
 * changes, so a frame asks nothing new. Pure Java. Render thread.
 */
public final class MenuBlurScreens {
	/** A blur not asked for this long means the game was shown without it: the next one fades in again. */
	private static final long GAP_MS = 100;
	private static long lastAt = Long.MIN_VALUE;
	private static long fadeFrom;
	private static WeakReference<Object> screen = new WeakReference<>(null);
	private static String list = "";
	private static boolean excluded;

	private MenuBlurScreens() {
	}

	/**
	 * The blur's share now ({@code nowMs}, wall clock), by Fade-in time and easing; 1 with no fade. {@code fallbackMs} is the fade a
	 * Fade-in time of 0 keeps (the line's default: 0 for none), eased out.
	 */
	public static float fade(ModuleState state, long nowMs, long fallbackMs) {
		if (lastAt == Long.MIN_VALUE || nowMs - lastAt > GAP_MS || nowMs < lastAt) {
			fadeFrom = nowMs;
		}
		lastAt = nowMs;
		int fadeMs = state.integer(MenuBlur.FADE_TIME);
		if (fadeMs <= 0) {
			return fallbackMs <= 0 ? 1 : MenuBlur.fadeIn(nowMs - fadeFrom, (int) fallbackMs, MenuBlur.EASE_OUT);
		}
		return MenuBlur.fadeIn(nowMs - fadeFrom, fadeMs, state.option(MenuBlur.EASING));
	}

	/** The answer kept for {@code shown}, or -1 when the screen or the list changed since (then {@link #remember}). */
	public static int known(Object shown, ModuleState state) {
		String now = state.text(MenuBlur.EXCLUDED);
		if (now.isEmpty()) {
			return 0;
		}
		return screen.get() == shown && now.equals(list) ? excluded ? 1 : 0 : -1;
	}

	/** Works out and keeps whether {@code shown} (its class name and title) is on the list. */
	public static boolean remember(Object shown, ModuleState state, String className, String title, boolean container, boolean pause) {
		list = state.text(MenuBlur.EXCLUDED);
		screen = new WeakReference<>(shown);
		excluded = MenuBlur.excluded(list, className, title, container, pause);
		return excluded;
	}
}

package com.flintclient.client.control;

/**
 * Which pause menu this launch shows (1.9.1 "New vs Old", {@code ui.look.pause}; read once per launch by {@link LookChoice}).
 * <ul>
 * <li>New UI (1.0.9, the default): Minecraft's own pause menu on every line, its buttons, order, layout and sounds untouched,
 * with Flint's strip of actions on it ({@code ui.widget.PauseStrip}: Switch world, Screenshots, Flint menu, the Friends card
 * with Invite friends).</li>
 * <li>Old UI (the 1.0.8 look): Flint's own pause screen ({@code control.rshift.FlintPauseScreen}) in place of Minecraft's, which
 * presses Minecraft's buttons; the player can keep Minecraft's instead ("Original Pause Screen"), which then carries the
 * Flint | Vanilla switch to come back. Never the strip.</li>
 * </ul>
 * Platform-free; the choices are pure so tests cover them.
 */
public final class PauseLook {
	private PauseLook() {
	}

	/** True when the player picked the Old UI's pause menu for this launch. */
	public static boolean old() {
		return LookChoice.isOld(LookChoice.Part.PAUSE);
	}

	/**
	 * Whether Flint's own pause screen takes the place of Minecraft's pause menu: only with the Old UI, for Minecraft's own pause
	 * menu (its exact class, with buttons), while the player keeps Flint's and it hasn't failed this session.
	 */
	public static boolean flintScreen(boolean old, boolean vanillaPauseMenu, boolean vanillaChosen, boolean failed) {
		return old && vanillaPauseMenu && !vanillaChosen && !failed;
	}

	/** Whether Flint's strip of actions goes on Minecraft's own pause menu: the New UI only. */
	public static boolean strip(boolean old) {
		return !old;
	}

	/** Whether the Flint | Vanilla switch goes on Minecraft's own pause menu (the player kept it): the Old UI only. */
	public static boolean vanillaSwitch(boolean old) {
		return old;
	}
}

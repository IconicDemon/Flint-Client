package com.flintclient.client.control.sound;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.control.store.ControlSettings;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.platform.MenuHost;

/**
 * The one way the menus play a {@link MenuSound}, the same on every Minecraft line: it decides whether the sound plays
 * ({@link #allowed}), then hands its sound event to the game through {@link MenuHost#playUiSound}, which plays it as an
 * interface sound, so Minecraft's master volume and its interface ("UI") volume, where the game has one, apply on top of
 * Flint's Volume setting. Render thread.
 *
 * <p>QA tours ({@code -Dflintqa.script}) log every sound that would play ("Flint menu sound: ui.open"), and run with the
 * game's master volume at 0, so a tour checks the sounds without anyone hearing them.
 */
public final class MenuSounds {
	/** The shortest time between two slider ticks: a fast drag ticks at most this often. */
	public static final long TICK_GAP_MILLIS = 70;
	/** Clicks closer than this are one action: only the first sounds. */
	public static final long CLICK_GAP_MILLIS = 40;

	private static final boolean LOG = System.getProperty("flintqa.script") != null || Boolean.getBoolean("flint.soundlog");
	private static final SoundGate OPEN_CLOSE = new SoundGate();
	private static long lastTick = Long.MIN_VALUE;
	private static long lastClick = Long.MIN_VALUE;
	private static long lastOpen = Long.MIN_VALUE;

	private MenuSounds() {
	}

	/** Plays {@code sound} when the settings allow it now. Never throws: a sound is never worth a broken screen. */
	public static void play(MenuSound sound) {
		try {
			ControlSettings settings = ControlState.settings();
			float volume = settings.soundVolume();
			boolean openClose = !sound.openOrClose() || settings.gameBool(GameOptions.MENU_SOUND);
			if (!allowed(sound, settings.soundsEnabled(), openClose, volume, Clock.millis())) {
				return;
			}
			if (LOG) {
				FlintLog.LOGGER.info("Flint menu sound: {} at {}", sound.event(), volume);
			}
			MenuHost.playUiSound(sound.event(), volume);
		} catch (RuntimeException | LinkageError e) {
			FlintLog.LOGGER.debug("Flint: a menu sound failed", e);
		}
	}

	/**
	 * The cue for one of Flint's menu screens appearing: {@link MenuSound#OPEN} when it opens over the game or a game screen
	 * (the title screen, the pause menu), but a {@link MenuSound#CLICK} when it comes from another of Flint's menu screens
	 * (the HUD page's EDIT FLINT MODS to the window, a tile to Social or Cosmetics, the window to the Library): the menu was
	 * open already, so that is moving to another page, not opening it again.
	 */
	public static MenuSound openCue(boolean fromMenu) {
		return fromMenu ? MenuSound.CLICK : MenuSound.OPEN;
	}

	/**
	 * The cue for one of Flint's menu screens leaving: {@link MenuSound#CLOSE} when it leaves Flint's menu (to the game, the
	 * title screen, the pause menu), a {@link MenuSound#CLICK} when it goes back to another of Flint's menu screens (the
	 * window's Close to the HUD page): the menu is still open.
	 */
	public static MenuSound closeCue(boolean toMenu) {
		return toMenu ? MenuSound.CLICK : MenuSound.CLOSE;
	}

	/** The cue for a close turned round mid-fade: the open after a close, a click after a click. */
	public static MenuSound reopenCue(MenuSound closeCue) {
		return closeCue == MenuSound.CLOSE ? MenuSound.OPEN : MenuSound.CLICK;
	}

	/**
	 * Whether {@code sound} plays at {@code nowMillis}: "Interface sounds" on, a volume above 0, for open and close also
	 * "Open and close sound" on ({@code openCloseOn}) and not the same cue within {@link SoundGate#QUIET_MILLIS} of the last
	 * (one opening reported twice; the other cue always plays, as a close right after an open), for a slider tick not within
	 * {@link #TICK_GAP_MILLIS} of the last tick, and for a click not within {@link #CLICK_GAP_MILLIS} of the last click (one
	 * action that moves twice, as a shortcut to a mod's page, clicks once) nor {@link SoundGate#QUIET_MILLIS} of the menu
	 * opening (a page the menu opens on is part of the opening). A sound that is allowed counts as played.
	 */
	static boolean allowed(MenuSound sound, boolean soundsOn, boolean openCloseOn, float volume, long nowMillis) {
		if (!soundsOn || !(volume > 0) || !openCloseOn) {
			return false;
		}
		return switch (sound) {
			case OPEN, CLOSE -> {
				boolean allow = OPEN_CLOSE.allow(sound == MenuSound.OPEN, nowMillis);
				if (allow && sound == MenuSound.OPEN) {
					lastOpen = nowMillis;
				}
				yield allow;
			}
			case TICK -> {
				if (within(lastTick, nowMillis, TICK_GAP_MILLIS)) {
					yield false;
				}
				lastTick = nowMillis;
				yield true;
			}
			case CLICK -> {
				if (within(lastClick, nowMillis, CLICK_GAP_MILLIS) || within(lastOpen, nowMillis, SoundGate.QUIET_MILLIS)) {
					yield false;
				}
				lastClick = nowMillis;
				yield true;
			}
		};
	}

	private static boolean within(long last, long nowMillis, long gap) {
		return last != Long.MIN_VALUE && nowMillis >= last && nowMillis - last < gap;
	}

	/** Forgets the last open, close and tick (tests). */
	static void reset() {
		lastTick = Long.MIN_VALUE;
		lastClick = Long.MIN_VALUE;
		lastOpen = Long.MIN_VALUE;
		OPEN_CLOSE.reset();
	}
}

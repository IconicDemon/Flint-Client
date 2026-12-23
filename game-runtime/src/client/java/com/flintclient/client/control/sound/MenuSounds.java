package com.flintclient.client.control.sound;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.control.store.ControlSettings;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.platform.MenuHost;

/**
 * The one way Flint plays a {@link MenuSound}, the same on every Minecraft line: it decides whether the sound plays
 * ({@link #allowed}), then hands its sound event to the game through {@link MenuHost#playUiSound}, which plays it as an
 * interface sound, so Minecraft's master volume and its interface ("UI") volume, where the game has one, apply on top of
 * Flint's Volume setting. Render thread.
 *
 * <p>Only one sound at a time: never two in one frame ({@link #FRAME_MILLIS}), and for {@link #TOGETHER_MILLIS} after a sound
 * only one that outranks it ({@link MenuSound#rank()}) plays, so a page change never covers a purchase and nothing stacks.
 *
 * <p>QA tours ({@code -Dflintqa.script}) and {@code -Dflint.soundlog=true} log every sound that plays ("Flint menu sound:
 * ui.open at 0.6") and every one held back ("Flint menu sound held back: ui.page"); tours run with the game's master volume
 * at 0, so they check the sounds without anyone hearing them.
 */
public final class MenuSounds {
	/** Page changes closer than this are one action (a shortcut to a mod's page moves twice): only the first sounds. */
	public static final long PAGE_GAP_MILLIS = 40;
	/** Friend cards closer than this (a burst of news) sound once. */
	public static final long NOTIFY_GAP_MILLIS = 2000;
	/** Two sounds closer than this are one moment: only the first is heard, whatever they are. */
	public static final long FRAME_MILLIS = 30;
	/** After a sound, for this long, only a sound that outranks it plays. */
	public static final long TOGETHER_MILLIS = 120;

	/** Whether sounds are logged (QA tours, {@code -Dflint.soundlog=true}). */
	public static final boolean LOG = System.getProperty("flintqa.script") != null || Boolean.getBoolean("flint.soundlog");
	private static final SoundGate OPEN_CLOSE = new SoundGate();
	private static long lastPage = Long.MIN_VALUE;
	private static long lastOpen = Long.MIN_VALUE;
	private static long lastNotify = Long.MIN_VALUE;
	private static long lastAny = Long.MIN_VALUE;
	private static MenuSound last;

	private MenuSounds() {
	}

	/** Plays {@code sound} when the settings allow it now. Never throws: a sound is never worth a broken screen. */
	public static void play(MenuSound sound) {
		try {
			ControlSettings settings = ControlState.settings();
			float volume = settings.soundVolume();
			boolean openClose = !sound.openOrClose() || settings.gameBool(GameOptions.MENU_SOUND);
			if (!allowed(sound, settings.soundsEnabled(), openClose, volume, Clock.millis())) {
				if (LOG) {
					FlintLog.LOGGER.info("Flint menu sound held back: {}", sound.event());
				}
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

	/** The outcome of something the player asked for: {@link MenuSound#CONFIRM} when it worked, {@link MenuSound#ERROR} if not. */
	public static void outcome(boolean worked) {
		play(worked ? MenuSound.CONFIRM : MenuSound.ERROR);
	}

	/**
	 * The cue for one of Flint's menu screens appearing: {@link MenuSound#OPEN} when it opens over the game or a game screen
	 * (the title screen, the pause menu), but a {@link MenuSound#PAGE} when it comes from another of Flint's menu screens
	 * (the HUD page's EDIT FLINT MODS to the window, a tile to Social or Cosmetics, the window to the Library): the menu was
	 * open already, so that is moving to another page, not opening it again.
	 */
	public static MenuSound openCue(boolean fromMenu) {
		return fromMenu ? MenuSound.PAGE : MenuSound.OPEN;
	}

	/**
	 * The cue for one of Flint's menu screens leaving: {@link MenuSound#CLOSE} when it leaves Flint's menu (to the game, the
	 * title screen, the pause menu), a {@link MenuSound#PAGE} when it goes back to another of Flint's menu screens (the
	 * window's Close to the HUD page): the menu is still open.
	 */
	public static MenuSound closeCue(boolean toMenu) {
		return toMenu ? MenuSound.PAGE : MenuSound.CLOSE;
	}

	/** The cue for a close turned round mid-fade: the open after a close, a page after a page. */
	public static MenuSound reopenCue(MenuSound closeCue) {
		return closeCue == MenuSound.CLOSE ? MenuSound.OPEN : MenuSound.PAGE;
	}

	/**
	 * Whether {@code sound} plays at {@code nowMillis}: "Interface sounds" on, a volume above 0, for open and close also
	 * "Open and close sound" on ({@code openCloseOn}); never two sounds within {@link #FRAME_MILLIS}; within
	 * {@link #TOGETHER_MILLIS} of the last sound only one that outranks it; open and close not the same cue within
	 * {@link SoundGate#QUIET_MILLIS} of the last (one opening reported twice; the other cue always plays, as a close right after
	 * an open); a page not within {@link #PAGE_GAP_MILLIS}
	 * of the last page nor {@link SoundGate#QUIET_MILLIS} of the menu opening (the page the menu opens on is part of the
	 * opening); a friend card not within {@link #NOTIFY_GAP_MILLIS} of the last. A sound that is allowed counts as played.
	 */
	static boolean allowed(MenuSound sound, boolean soundsOn, boolean openCloseOn, float volume, long nowMillis) {
		if (!soundsOn || !(volume > 0) || !openCloseOn) {
			return false;
		}
		if (within(lastAny, nowMillis, FRAME_MILLIS)) {
			return false;
		}
		if (within(lastAny, nowMillis, TOGETHER_MILLIS) && last != null && sound.rank() <= last.rank() && !followsOn(last, sound)) {
			return false;
		}
		boolean allow = switch (sound) {
			case OPEN, CLOSE -> {
				boolean ok = OPEN_CLOSE.allow(sound == MenuSound.OPEN, nowMillis);
				if (ok && sound == MenuSound.OPEN) {
					lastOpen = nowMillis;
				}
				yield ok;
			}
			case PAGE -> {
				if (within(lastPage, nowMillis, PAGE_GAP_MILLIS) || within(lastOpen, nowMillis, SoundGate.QUIET_MILLIS)) {
					yield false;
				}
				lastPage = nowMillis;
				yield true;
			}
			case NOTIFY -> {
				if (within(lastNotify, nowMillis, NOTIFY_GAP_MILLIS)) {
					yield false;
				}
				lastNotify = nowMillis;
				yield true;
			}
			case CONFIRM, ERROR -> true;
		};
		if (allow) {
			lastAny = nowMillis;
			last = sound;
		}
		return allow;
	}

	/**
	 * Whether {@code sound} may follow {@code previous} closely though it doesn't outrank it: a close right after an open (and
	 * the other way round; {@link SoundGate} keeps one cue from doubling).
	 */
	private static boolean followsOn(MenuSound previous, MenuSound sound) {
		return sound.openOrClose() && previous.openOrClose();
	}

	private static boolean within(long at, long nowMillis, long gap) {
		return at != Long.MIN_VALUE && nowMillis >= at && nowMillis - at < gap;
	}

	/** Forgets every sound played (tests). */
	static void reset() {
		lastPage = Long.MIN_VALUE;
		lastOpen = Long.MIN_VALUE;
		lastNotify = Long.MIN_VALUE;
		lastAny = Long.MIN_VALUE;
		last = null;
		OPEN_CLOSE.reset();
	}
}

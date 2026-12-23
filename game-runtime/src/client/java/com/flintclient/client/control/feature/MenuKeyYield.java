package com.flintclient.client.control.feature;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.control.model.MenuKeyChoice;
import com.flintclient.client.control.store.ControlSettings;
import org.jspecify.annotations.Nullable;

/**
 * Right Shift shared with another mod (1.0.9, every line): Flint never forces its menu over another mod's. Flint's menu key is
 * Right Shift by default; some mods answer that key with their own key handling (not a Minecraft key mapping, so {@code KeyYield}
 * can't see them). When, right after a fresh Right Shift press in game, another mod's own screen opens, that mod answered the key:
 * with {@link MenuKeyChoice#AUTO} (the default) Flint steps aside on that profile. It remembers that
 * ({@link GameOptions#MENU_KEY_STEPPED_ASIDE}), says so once ({@link #NOTICE}) and from then on leaves its menu key unbound
 * <em>in the game's memory only</em> ({@link #shouldUnbind}). options.txt keeps Right Shift (each line's options save writes the
 * default back while {@link #unbound()}), so a launcher copying keys between profiles never carries the step aside to a profile
 * without that mod, and never undoes it on this one. Flint's menu then opens from the pause menu, or from any key the player sets in
 * Controls (a key the player sets is theirs: the step aside is forgotten). With {@link MenuKeyChoice#FLINT} Right Shift stays
 * Flint's: the other mod's screen is kept from opening on that press ({@link Verdict#BLOCK}).
 *
 * <p>The rules are pure ({@link #watching}, {@link #verdict}, {@link #otherModScreen}, {@link #change}, {@link #menuRef}); the
 * session state is a few fields each line's platform code feeds ({@link #tick}, {@link #pressed}). No other mod is named
 * anywhere: any screen of another mod counts. Render thread.
 */
public final class MenuKeyYield {
	/** Flint's menu key at its default, as Minecraft saves it. */
	public static final String RIGHT_SHIFT = "key.keyboard.right.shift";
	/**
	 * How many client ticks after the press a screen opening still counts as the answer: the same tick (a mod that opens at the
	 * end of the tick) and the next two (a mod that reads the key at the start of a tick).
	 */
	static final int ANSWER_TICKS = 2;
	/**
	 * The one notice, in the notice card's "title · line" form. Both fit the narrowest card (1.8.9's) whole: the title on one
	 * line (the key's name never split), the line on two (never cut short). Settings and Controls say the rest.
	 */
	public static final String NOTICE = "Right Shift is in use · Another mod has it. Open Flint from the pause menu";

	private static long tick;
	private static long pressedAt = Long.MIN_VALUE / 2;
	private static boolean deferred;
	private static boolean downAtTick;
	private static boolean unbound;
	private static boolean menuKeyLast;
	private static @Nullable MenuKeyChoice seen;
	/** What {@link #steppedAsideFor} saves: "screen:" and the other mod's screen class, or "key:" and its key mapping's name. */
	public static final String SCREEN_REF = "screen:";
	public static final String KEY_REF = "key:";

	private MenuKeyYield() {
	}

	// ---------- the rules (pure) ----------

	/**
	 * Whether Flint watches for another mod answering its menu key: Other mods first, not already stepped aside, and the key is
	 * Right Shift at its default (a key the player chose is theirs, so it is never given away).
	 */
	public static boolean watching(MenuKeyChoice choice, boolean steppedAside, String boundKey, boolean atDefault) {
		return choice == MenuKeyChoice.AUTO && !steppedAside && atDefault && RIGHT_SHIFT.equals(boundKey);
	}

	/** Whether Right Shift is Flint's whatever else answers it: Flint menu chosen and the menu key on Right Shift. */
	public static boolean forced(MenuKeyChoice choice, String boundKey) {
		return choice == MenuKeyChoice.FLINT && RIGHT_SHIFT.equals(boundKey);
	}

	/**
	 * Whether Flint's menu key is left unbound in the game's memory this session: it stepped aside on this profile, Other mods
	 * first is still chosen and the key (as options.txt has it) is Right Shift at its default.
	 */
	public static boolean shouldUnbind(MenuKeyChoice choice, boolean steppedAside, String boundKey, boolean atDefault) {
		return choice == MenuKeyChoice.AUTO && steppedAside && atDefault && RIGHT_SHIFT.equals(boundKey);
	}

	/** Whether a screen class is one of Flint's own (its menu, its windows). */
	public static boolean flintScreen(@Nullable String className) {
		return className != null && (className.startsWith("com.flintclient.client.") || className.startsWith("com.flintclient.legacy."));
	}

	/** Whether a class is the game's own (any line's names: mapped, intermediary, Realms). */
	static boolean gameClass(String className) {
		return className.startsWith("net.minecraft.") || className.startsWith("com.mojang.") || className.startsWith("java.");
	}

	/**
	 * Whether {@code screen} is another mod's own screen: neither the game's nor Flint's, and not a mod's copy of one of the
	 * game's screens (a chat, inventory, container or pause screen made by extending the game's: those open on their own keys,
	 * Shift held or not). Every class between it and {@code base} (the game's plain screen class) is looked at.
	 */
	public static boolean otherModScreen(@Nullable Class<?> screen, Class<?> base) {
		if (screen == null || screen == base) {
			return false;
		}
		for (Class<?> k = screen; k != null && k != base && k != Object.class; k = k.getSuperclass()) {
			if (!otherModClass(k.getName())) {
				return false;
			}
		}
		return true;
	}

	/**
	 * {@link #otherModScreen} by class names: the screen's own, then each class it extends up to (not including) the game's
	 * plain screen class. Another mod's own screen only when none is the game's or Flint's.
	 */
	static boolean otherModScreen(String... chain) {
		if (chain.length == 0) {
			return false;
		}
		for (String name : chain) {
			if (!otherModClass(name)) {
				return false;
			}
		}
		return true;
	}

	private static boolean otherModClass(@Nullable String name) {
		return name != null && !name.isEmpty() && !flintScreen(name) && !gameClass(name);
	}

	/** What happens to another mod's screen about to open. */
	public enum Verdict {
		/** It opens. */
		PASS,
		/** It opens, and it is that mod's answer to Right Shift: Flint steps aside (Other mods first). */
		STEP_ASIDE,
		/** It is kept from opening: Right Shift is Flint's (Flint menu chosen) and Flint's menu is up or opens on that press. */
		BLOCK
	}

	/**
	 * What happens to another mod's screen opening (the caller checked {@link #otherModScreen}).
	 *
	 * @param watching Flint watches for an answer ({@link #watching})
	 * @param forced Right Shift is Flint's ({@link #forced})
	 * @param pressNow a fresh press of the key is happening now ({@link #freshPress}: the screen opens in the key event)
	 * @param sincePress client ticks since the key was last pressed in game (0: this tick)
	 * @param before the screen showing now, by class name: null for the game itself
	 * @param menuKeyLast the latest key or mouse button that went down was the menu key ({@link #menuKeyLast()}): another key
	 *     pressed after Right Shift (X in another mod's Shift + X) is what opened the screen, so it is no answer to Right Shift
	 */
	public static Verdict verdict(boolean watching, boolean forced, boolean pressNow, long sincePress, @Nullable String before,
		boolean menuKeyLast) {
		if (!watching && !forced || !menuKeyLast) {
			return Verdict.PASS;
		}
		boolean recent = sincePress >= 0 && sincePress <= ANSWER_TICKS;
		boolean answer;
		if (before == null) {
			// Over the game: in the key event, or (Flint watching, its menu waiting for the tick's end) a moment after the press.
			answer = pressNow || (watching && recent);
		} else {
			// Flint's menu opened on the same press a moment before (the other mod opens at the end of the tick or the next one).
			answer = flintScreen(before) && recent;
		}
		if (!answer) {
			return Verdict.PASS;
		}
		return forced ? Verdict.BLOCK : Verdict.STEP_ASIDE;
	}

	/** Whether a press is fresh: its click is still queued, or the key went down since the last tick (not merely held). */
	public static boolean freshPress(boolean clickQueued, boolean downNow, boolean downLastTick) {
		return clickQueued || (downNow && !downLastTick);
	}

	/** What a change of the choice asks for. */
	public enum Change {
		NONE,
		/** Flint menu picked: forget the step aside and give the menu Right Shift again. */
		TAKE_BACK,
		/** Other mods first picked again: forget the step aside, give the menu Right Shift again and watch again. */
		WATCH_AGAIN
	}

	/** What going from {@code before} (null: not seen yet this session) to {@code now} asks for. */
	public static Change change(@Nullable MenuKeyChoice before, MenuKeyChoice now) {
		if (before == null || before == now) {
			return Change.NONE;
		}
		return now == MenuKeyChoice.FLINT ? Change.TAKE_BACK : Change.WATCH_AGAIN;
	}

	/**
	 * How a hint names Flint's menu: with the key that opens it ("the Flint menu (Right Shift)", "the Flint menu (M)") while one
	 * does, else only "the Flint menu" (its way in is then the pause menu), never a key that no longer opens it.
	 */
	public static String menuRef(@Nullable String keyName) {
		return keyName == null || keyName.isBlank() ? "the Flint menu" : "the Flint menu (" + keyName.strip() + ")";
	}

	/**
	 * The Settings row's line under "Right Shift opens" (muted, in place of its description), or null for the description: Flint
	 * gave Right Shift away on this profile (the row's reset arrow then asks again: {@link #askAgain}), or the menu key is another
	 * key (the choice then doesn't apply).
	 */
	public static @Nullable String rowNote(MenuKeyChoice choice, boolean steppedAside, @Nullable String menuKeyName, boolean onRightShift) {
		if (choice == MenuKeyChoice.AUTO && steppedAside) {
			return "Another mod has Right Shift. Pick Flint menu, or reset to ask again";
		}
		if (!onRightShift && menuKeyName != null && !menuKeyName.isBlank()) {
			return "Flint's menu opens with " + menuKeyName.strip() + ", so this doesn't apply";
		}
		return null;
	}

	// ---------- the session (each line's platform code feeds it) ----------

	/** Once per client tick, at its start; {@code keyDown}: whether the menu key is held now (for {@link #downLastTick}). */
	public static void tick(boolean keyDown) {
		tick++;
		downAtTick = keyDown;
	}

	/** Whether the menu key was held at the start of this tick. */
	public static boolean downLastTick() {
		return downAtTick;
	}

	/** Flint's menu key was pressed in game (no screen up), whatever the choice. */
	public static void pressed() {
		pressedAt = tick;
	}

	/**
	 * A key or mouse button went down (each line's keyboard and mouse handlers, first thing; a key's repeats don't count):
	 * {@code menuKey}, whether it is Right Shift. Any other press after Right Shift ends Right Shift's answer window, so a screen
	 * another key opens (Shift + X, a click) is never read as an answer to Right Shift.
	 */
	public static void downEvent(boolean menuKey) {
		menuKeyLast = menuKey;
	}

	/** Whether the latest key or button that went down was the menu key (false before any input, so nothing counts). */
	public static boolean menuKeyLast() {
		return menuKeyLast;
	}

	/** Client ticks since the last {@link #pressed}. */
	public static long sincePress() {
		return tick - pressedAt;
	}

	/** Flint's menu waits for the end of this tick, so a mod that answers the key later in the tick goes first. */
	public static void defer() {
		deferred = true;
	}

	/** Whether an opening was deferred this tick (and forgets it). */
	public static boolean takeDeferred() {
		boolean was = deferred;
		deferred = false;
		return was;
	}

	/** Whether Flint's menu key is unbound in memory now for the step aside (options.txt keeps Right Shift). */
	public static boolean unbound() {
		return unbound;
	}

	/** The platform unbound (true) or restored (false) the menu key in memory. */
	public static void unbound(boolean value) {
		unbound = value;
	}

	/** The choice now; what changed since the last call (the first call of a session only notes it). */
	public static Change poll() {
		if (ControlState.settingsIfLoaded() == null) {
			// Not read yet: the saved choice isn't known, so nothing is noted (it would read as a change once it is).
			return Change.NONE;
		}
		MenuKeyChoice now = choice();
		Change c = change(seen, now);
		seen = now;
		if (c != Change.NONE) {
			rememberSteppedAside(false);
			FlintLog.LOGGER.info("Flint: Right Shift opens: {}", now.label());
		}
		return c;
	}

	// ---------- the profile's settings ----------

	/** The profile's choice ({@link GameOptions#MENU_KEY_CHOICE}); Other mods first before the settings load. */
	public static MenuKeyChoice choice() {
		ControlSettings s = ControlState.settingsIfLoaded();
		return s == null ? MenuKeyChoice.AUTO : s.game(GameOptions.MENU_KEY_CHOICE);
	}

	/** Whether Flint already gave Right Shift to another mod on this profile. */
	public static boolean steppedAside() {
		ControlSettings s = ControlState.settingsIfLoaded();
		return s != null && s.gameBool(GameOptions.MENU_KEY_STEPPED_ASIDE);
	}

	/** Remembers (or forgets) the step aside for the profile, saved at once (a crash must not show the notice again). */
	public static void rememberSteppedAside(boolean value) {
		ControlSettings s = ControlState.settingsIfLoaded();
		if (s != null && s.setGame(GameOptions.MENU_KEY_STEPPED_ASIDE, value)) {
			try {
				s.save();
			} catch (RuntimeException e) {
				FlintLog.LOGGER.debug("Flint: couldn't save the Right Shift choice", e);
			}
		}
	}

	/**
	 * Called when Flint stepped aside: remembered with what answered ({@code ref}: {@link #SCREEN_REF} and the other mod's screen
	 * class, or {@link #KEY_REF} and its key mapping's name, so {@link #forgetIfGone} can tell once that mod is removed), logged.
	 * The caller unbinds the key in memory and shows {@link #NOTICE}.
	 */
	public static void steppedAsideFor(String ref) {
		ControlSettings s = ControlState.settingsIfLoaded();
		if (s != null) {
			s.setGame(GameOptions.MENU_KEY_STEPPED_FOR, ref.length() > 200 ? ref.substring(0, 200) : ref);
		}
		rememberSteppedAside(true);
		FlintLog.LOGGER.info("Flint: another mod answered Right Shift ({}); Flint's menu now opens from the pause menu or a key set in Controls",
			ref);
	}

	/**
	 * Whether what Flint stepped aside for is gone (pure): its screen class no longer loads, or no key mapping has its name any
	 * more (the mod was removed from the profile). An empty or unknown {@code ref} (saved before 1.0.9's last build) is kept.
	 */
	public static boolean refGone(@Nullable String ref, java.util.function.Predicate<String> classLoads,
		java.util.function.Predicate<String> keyExists) {
		if (ref == null) {
			return false;
		}
		if (ref.startsWith(SCREEN_REF) && ref.length() > SCREEN_REF.length()) {
			return !classLoads.test(ref.substring(SCREEN_REF.length()));
		}
		if (ref.startsWith(KEY_REF) && ref.length() > KEY_REF.length()) {
			return !keyExists.test(ref.substring(KEY_REF.length()));
		}
		return false;
	}

	/**
	 * Once after start-up, every mod's keys made: Flint forgets the step aside quietly when what it stepped aside for is gone
	 * ({@link #refGone}), so Right Shift is Flint's again on a profile the other mod left. Returns whether it forgot.
	 */
	public static boolean forgetIfGone(java.util.function.Predicate<String> keyExists) {
		ControlSettings s = ControlState.settingsIfLoaded();
		if (s == null || !steppedAside()) {
			return false;
		}
		String ref = s.game(GameOptions.MENU_KEY_STEPPED_FOR);
		if (!refGone(ref, MenuKeyYield::classLoads, keyExists)) {
			return false;
		}
		s.setGame(GameOptions.MENU_KEY_STEPPED_FOR, "");
		rememberSteppedAside(false);
		FlintLog.LOGGER.info("Flint: what had Right Shift ({}) is gone from this profile; Right Shift opens Flint's menu again", ref);
		return true;
	}

	private static boolean classLoads(String name) {
		try {
			Class.forName(name, false, MenuKeyYield.class.getClassLoader());
			return true;
		} catch (ClassNotFoundException | LinkageError e) {
			return false;
		}
	}

	/**
	 * The row's reset arrow while Flint has stepped aside ("reset to ask again"): Other mods first stays chosen, the step aside is
	 * forgotten, and the platform gives the menu Right Shift back at the next tick; Flint watches again.
	 */
	public static void askAgain() {
		ControlSettings s = ControlState.settingsIfLoaded();
		if (s != null) {
			s.setGame(GameOptions.MENU_KEY_STEPPED_FOR, "");
		}
		rememberSteppedAside(false);
		FlintLog.LOGGER.info("Flint: Right Shift asked again (reset); Flint watches for another mod answering it");
	}

	/**
	 * The player bound a key to Flint's menu while it had stepped aside: that key is theirs, so the step aside is forgotten. Right
	 * Shift picked again (the reset arrow, Set key, Controls' Reset) means Right Shift for Flint: Flint menu is chosen, so it is
	 * never given away again and no second notice shows.
	 */
	public static void playerBoundKey(String key) {
		unbound = false;
		if (RIGHT_SHIFT.equals(key)) {
			ControlSettings s = ControlState.settingsIfLoaded();
			if (s != null) {
				s.setGame(GameOptions.MENU_KEY_CHOICE, MenuKeyChoice.FLINT);
			}
		}
		rememberSteppedAside(false);
		FlintLog.LOGGER.info("Flint: the menu key is {} now (set by the player); Flint no longer steps aside on Right Shift", key);
	}

	/** QA: picks the choice by its saved name ("auto", "flint") as the Settings row does; the next tick acts on it. */
	public static String choose(String name) {
		ControlSettings s = ControlState.settings();
		MenuKeyChoice choice = "flint".equalsIgnoreCase(name) ? MenuKeyChoice.FLINT : MenuKeyChoice.AUTO;
		s.setGame(GameOptions.MENU_KEY_CHOICE, choice);
		s.save();
		return state();
	}

	/** QA: the profile's choice, whether Flint stepped aside and whether the key is unbound in memory for it. */
	public static String state() {
		return "choice=" + choice().name().toLowerCase(java.util.Locale.ROOT) + " steppedAside=" + steppedAside() + " unboundInMemory="
			+ unbound;
	}

	/** For tests: a fresh session. */
	static void resetSession() {
		tick = 0;
		pressedAt = Long.MIN_VALUE / 2;
		deferred = false;
		downAtTick = false;
		unbound = false;
		menuKeyLast = false;
		seen = null;
	}
}

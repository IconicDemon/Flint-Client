package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.control.model.MenuKeyChoice;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MenuKeyYieldTest {
	private static final String RSHIFT = MenuKeyYield.RIGHT_SHIFT;
	private static final String FLINT_MENU = "com.flintclient.client.control.rshift.FlintMenu";
	private static final String OTHER = "com.example.othermod.MenuScreen";
	private static final String OTHER_PAGE = "com.example.othermod.SettingsPage";
	private static final String CHAT = "net.minecraft.client.gui.screens.ChatScreen";
	private static final String CONTAINER = "net.minecraft.client.gui.screens.inventory.AbstractContainerScreen";
	private static final String INVENTORY = "net.minecraft.client.gui.screens.inventory.InventoryScreen";

	@BeforeEach
	void freshSession() {
		MenuKeyYield.resetSession();
	}

	@Test
	void watchesOnlyRightShiftAtItsDefaultWithOtherModsFirst() {
		assertTrue(MenuKeyYield.watching(MenuKeyChoice.AUTO, false, RSHIFT, true));
		// Flint menu chosen, or already stepped aside: nothing to watch.
		assertFalse(MenuKeyYield.watching(MenuKeyChoice.FLINT, false, RSHIFT, true));
		assertFalse(MenuKeyYield.watching(MenuKeyChoice.AUTO, true, RSHIFT, true));
		// A key the player chose is theirs: never given away.
		assertFalse(MenuKeyYield.watching(MenuKeyChoice.AUTO, false, "key.keyboard.m", false));
		assertFalse(MenuKeyYield.watching(MenuKeyChoice.AUTO, false, RSHIFT, false));
	}

	@Test
	void flintMenuForcesOnlyOnRightShift() {
		assertTrue(MenuKeyYield.forced(MenuKeyChoice.FLINT, RSHIFT));
		assertFalse(MenuKeyYield.forced(MenuKeyChoice.AUTO, RSHIFT));
		assertFalse(MenuKeyYield.forced(MenuKeyChoice.FLINT, "key.keyboard.m"));
	}

	@Test
	void theStepAsideIsKeptInMemoryOnlyWhileItApplies() {
		assertTrue(MenuKeyYield.shouldUnbind(MenuKeyChoice.AUTO, true, RSHIFT, true));
		// Not stepped aside, Flint menu chosen, or a key the player chose (options.txt has it): the key stays.
		assertFalse(MenuKeyYield.shouldUnbind(MenuKeyChoice.AUTO, false, RSHIFT, true));
		assertFalse(MenuKeyYield.shouldUnbind(MenuKeyChoice.FLINT, true, RSHIFT, true));
		assertFalse(MenuKeyYield.shouldUnbind(MenuKeyChoice.AUTO, true, "key.keyboard.m", false));
	}

	@Test
	void onlyAnotherModsOwnScreenCounts() {
		assertTrue(MenuKeyYield.otherModScreen(OTHER));
		assertTrue(MenuKeyYield.otherModScreen(OTHER_PAGE, OTHER));
		// The game's own screens (mapped and intermediary names, Realms) and Flint's own on every line.
		assertFalse(MenuKeyYield.otherModScreen(CHAT));
		assertFalse(MenuKeyYield.otherModScreen("net.minecraft.class_408"));
		assertFalse(MenuKeyYield.otherModScreen("com.mojang.realmsclient.RealmsMainScreen"));
		assertFalse(MenuKeyYield.otherModScreen(FLINT_MENU));
		assertFalse(MenuKeyYield.otherModScreen("com.flintclient.legacy.ui.SomeScreen"));
		assertFalse(MenuKeyYield.otherModScreen());
		assertFalse(MenuKeyYield.otherModScreen((String) null));
		assertFalse(MenuKeyYield.otherModScreen(""));
		assertTrue(MenuKeyYield.flintScreen(FLINT_MENU));
		assertFalse(MenuKeyYield.flintScreen(OTHER));
		// By class: the plain screen class itself, or none, is never another mod's.
		assertFalse(MenuKeyYield.otherModScreen(null, Object.class));
		assertFalse(MenuKeyYield.otherModScreen(String.class, String.class));
	}

	@Test
	void aModsCopyOfTheGamesChatOrContainerScreenIsNoAnswer() {
		// Right Shift + / opens chat on some layouts: a chat mod's chat (extending the game's) is never "another mod answered".
		assertFalse(MenuKeyYield.otherModScreen("com.example.chatmod.BetterChatScreen", CHAT));
		// Nor an inventory mod's inventory, several levels down the game's container screens.
		assertFalse(MenuKeyYield.otherModScreen("com.example.invmod.SortedInventory", INVENTORY, CONTAINER));
		// 1.8.9's names too.
		assertFalse(MenuKeyYield.otherModScreen("com.example.chatmod.Chat189", "net.minecraft.client.gui.screen.ChatScreen"));
		// A mod's screen extending a Flint screen is Flint's business, not an answer.
		assertFalse(MenuKeyYield.otherModScreen("com.example.addon.Page", FLINT_MENU));
	}

	@Test
	void anotherModsScreenOnAFreshPressIsItsAnswer() {
		// Watching (Other mods first), over the game: in the key event, or at the end of the press's tick or the next two.
		assertEquals(MenuKeyYield.Verdict.STEP_ASIDE, MenuKeyYield.verdict(true, false, true, Long.MAX_VALUE, null, true));
		assertEquals(MenuKeyYield.Verdict.STEP_ASIDE, MenuKeyYield.verdict(true, false, false, 0, null, true));
		assertEquals(MenuKeyYield.Verdict.STEP_ASIDE, MenuKeyYield.verdict(true, false, false, 2, null, true));
		assertEquals(MenuKeyYield.Verdict.PASS, MenuKeyYield.verdict(true, false, false, 3, null, true));
		// Flint's menu came up on the same press a moment before: the other mod's screen replacing it is the answer...
		assertEquals(MenuKeyYield.Verdict.STEP_ASIDE, MenuKeyYield.verdict(true, false, false, 1, FLINT_MENU, true));
		// ...but not a screen opened from Flint's menu long after the press (a button in it).
		assertEquals(MenuKeyYield.Verdict.PASS, MenuKeyYield.verdict(true, false, true, 40, FLINT_MENU, true));
		// Over another mod's screen: never.
		assertEquals(MenuKeyYield.Verdict.PASS, MenuKeyYield.verdict(true, false, true, 0, "com.example.othermod.OtherScreen", true));
		// Not watching and not forced (stepped aside, a key the player chose): nothing.
		assertEquals(MenuKeyYield.Verdict.PASS, MenuKeyYield.verdict(false, false, true, 0, null, true));
	}

	@Test
	void flintMenuChosenKeepsTheOtherScreenClosedOnThePress() {
		// The other mod opens at the end of the tick or at the next tick's start, over Flint's menu: kept closed.
		assertEquals(MenuKeyYield.Verdict.BLOCK, MenuKeyYield.verdict(false, true, false, 0, FLINT_MENU, true));
		assertEquals(MenuKeyYield.Verdict.BLOCK, MenuKeyYield.verdict(false, true, false, 1, FLINT_MENU, true));
		assertEquals(MenuKeyYield.Verdict.BLOCK, MenuKeyYield.verdict(false, true, false, 2, FLINT_MENU, true));
		// In the key event, before Flint's menu opens on that press: kept closed, Flint's menu opens next.
		assertEquals(MenuKeyYield.Verdict.BLOCK, MenuKeyYield.verdict(false, true, true, Long.MAX_VALUE, null, true));
		// Over the game a moment after a press Flint's menu didn't open on (nothing of Flint's up): it opens.
		assertEquals(MenuKeyYield.Verdict.PASS, MenuKeyYield.verdict(false, true, false, 1, null, true));
		// Long after the press (a button in Flint's menu): it opens.
		assertEquals(MenuKeyYield.Verdict.PASS, MenuKeyYield.verdict(false, true, false, 40, FLINT_MENU, true));
	}

	@Test
	void rightShiftThenXInTheSameTickIsXsScreenNotAnAnswer() {
		// Right Shift is a modifier in another mod's Shift + X: both go down before the next tick, X opens that mod's screen.
		MenuKeyYield.tick(false);
		MenuKeyYield.downEvent(true);
		MenuKeyYield.downEvent(false);
		assertFalse(MenuKeyYield.menuKeyLast());
		// The press is fresh (its click still queued) and recent, but X came after it: the screen opens, Flint stays.
		assertEquals(MenuKeyYield.Verdict.PASS, MenuKeyYield.verdict(true, false, true, 0, null, MenuKeyYield.menuKeyLast()));
		assertEquals(MenuKeyYield.Verdict.PASS, MenuKeyYield.verdict(true, false, false, 1, FLINT_MENU, MenuKeyYield.menuKeyLast()));
	}

	@Test
	void rightShiftThenXWithFlintMenuChosenStillOpensTheOtherScreen() {
		MenuKeyYield.downEvent(true);
		MenuKeyYield.downEvent(false);
		// Flint menu chosen keeps only Right Shift's own answer closed, never another key's screen.
		assertEquals(MenuKeyYield.Verdict.PASS, MenuKeyYield.verdict(false, true, true, 0, null, MenuKeyYield.menuKeyLast()));
		assertEquals(MenuKeyYield.Verdict.PASS, MenuKeyYield.verdict(false, true, false, 0, FLINT_MENU, MenuKeyYield.menuKeyLast()));
		// A click after Right Shift (a mouse button: never the menu key) ends the window the same way.
		MenuKeyYield.downEvent(true);
		assertTrue(MenuKeyYield.menuKeyLast());
		assertEquals(MenuKeyYield.Verdict.BLOCK, MenuKeyYield.verdict(false, true, true, 0, null, MenuKeyYield.menuKeyLast()));
		MenuKeyYield.downEvent(false);
		assertEquals(MenuKeyYield.Verdict.PASS, MenuKeyYield.verdict(false, true, true, 0, null, MenuKeyYield.menuKeyLast()));
	}

	@Test
	void noInputYetIsNeverAnAnswer() {
		assertFalse(MenuKeyYield.menuKeyLast());
		assertEquals(MenuKeyYield.Verdict.PASS, MenuKeyYield.verdict(true, false, true, 0, null, MenuKeyYield.menuKeyLast()));
	}

	@Test
	void theStepAsideIsForgottenOnceWhatHadRightShiftIsGone() {
		java.util.function.Predicate<String> loads = name -> name.equals(OTHER);
		java.util.function.Predicate<String> keys = name -> name.equals("key.othermod.menu");
		assertFalse(MenuKeyYield.refGone(MenuKeyYield.SCREEN_REF + OTHER, loads, keys));
		assertTrue(MenuKeyYield.refGone(MenuKeyYield.SCREEN_REF + "com.example.removed.Menu", loads, keys));
		assertFalse(MenuKeyYield.refGone(MenuKeyYield.KEY_REF + "key.othermod.menu", loads, keys));
		assertTrue(MenuKeyYield.refGone(MenuKeyYield.KEY_REF + "key.removed.menu", loads, keys));
		// Saved before the reference was kept, or unreadable: the step aside stays.
		assertFalse(MenuKeyYield.refGone("", loads, keys));
		assertFalse(MenuKeyYield.refGone(null, loads, keys));
		assertFalse(MenuKeyYield.refGone(MenuKeyYield.SCREEN_REF, loads, keys));
		assertFalse(MenuKeyYield.refGone("something else", loads, keys));
	}

	@Test
	void onlyAFreshPressCountsNotAHeldKey() {
		assertTrue(MenuKeyYield.freshPress(true, true, true), "a queued click");
		assertTrue(MenuKeyYield.freshPress(false, true, false), "down since the last tick");
		assertFalse(MenuKeyYield.freshPress(false, true, true), "held from before (Right Shift + / for chat)");
		assertFalse(MenuKeyYield.freshPress(false, false, false));
	}

	@Test
	void eitherChoiceForgetsTheStepAside() {
		assertEquals(MenuKeyYield.Change.NONE, MenuKeyYield.change(null, MenuKeyChoice.AUTO));
		assertEquals(MenuKeyYield.Change.NONE, MenuKeyYield.change(null, MenuKeyChoice.FLINT));
		assertEquals(MenuKeyYield.Change.NONE, MenuKeyYield.change(MenuKeyChoice.AUTO, MenuKeyChoice.AUTO));
		assertEquals(MenuKeyYield.Change.TAKE_BACK, MenuKeyYield.change(MenuKeyChoice.AUTO, MenuKeyChoice.FLINT));
		assertEquals(MenuKeyYield.Change.WATCH_AGAIN, MenuKeyYield.change(MenuKeyChoice.FLINT, MenuKeyChoice.AUTO));
	}

	@Test
	void hintsNameTheRealKeyOrOnlyTheMenu() {
		assertEquals("the Flint menu (Right Shift)", MenuKeyYield.menuRef("Right Shift"));
		assertEquals("the Flint menu (M)", MenuKeyYield.menuRef("M"));
		// No key opens it after Flint stepped aside: never a key that no longer opens the menu.
		assertEquals("the Flint menu", MenuKeyYield.menuRef(null));
		assertEquals("the Flint menu", MenuKeyYield.menuRef(""));
		assertEquals("the Flint menu", MenuKeyYield.menuRef("  "));
	}

	@Test
	void theSettingsRowSaysWhereRightShiftIs() {
		assertEquals("Another mod has Right Shift. Pick Flint menu, or reset to ask again",
			MenuKeyYield.rowNote(MenuKeyChoice.AUTO, true, "", true));
		assertEquals("Flint's menu opens with M, so this doesn't apply", MenuKeyYield.rowNote(MenuKeyChoice.AUTO, false, "M", false));
		assertNull(MenuKeyYield.rowNote(MenuKeyChoice.AUTO, false, "Right Shift", true));
		assertNull(MenuKeyYield.rowNote(MenuKeyChoice.FLINT, false, "Right Shift", true));
	}

	@Test
	void sessionCountsTicksSinceThePress() {
		MenuKeyYield.tick(false);
		MenuKeyYield.pressed();
		assertEquals(0, MenuKeyYield.sincePress());
		MenuKeyYield.tick(true);
		assertTrue(MenuKeyYield.downLastTick());
		MenuKeyYield.tick(false);
		assertEquals(2, MenuKeyYield.sincePress());
		assertFalse(MenuKeyYield.takeDeferred());
		MenuKeyYield.defer();
		assertTrue(MenuKeyYield.takeDeferred());
		assertFalse(MenuKeyYield.takeDeferred(), "a deferred opening is taken once");
	}

	@Test
	void noPressYetIsNeverRecent() {
		assertEquals(MenuKeyYield.Verdict.PASS, MenuKeyYield.verdict(true, false, false, MenuKeyYield.sincePress(), null, true));
	}

	@Test
	void theChoiceDefaultsToOtherModsFirstAndIsSaved() {
		assertEquals(MenuKeyChoice.AUTO, GameOptions.MENU_KEY_CHOICE.defaultValue());
		assertTrue(GameOptions.ALL.contains(GameOptions.MENU_KEY_CHOICE));
		assertTrue(GameOptions.ALL.contains(GameOptions.MENU_KEY_STEPPED_ASIDE));
		assertFalse(GameOptions.MENU_KEY_STEPPED_ASIDE.defaultValue());
		assertTrue(GameOptions.ALL.contains(GameOptions.MENU_KEY_STEPPED_FOR));
		assertEquals("", GameOptions.MENU_KEY_STEPPED_FOR.defaultValue());
	}

	@Test
	void theNoticeIsOneCalmCardWithTheKeyNameWhole() {
		String[] parts = MenuKeyYield.NOTICE.split(" · ");
		assertEquals(2, parts.length, "title · line");
		assertEquals("Right Shift is in use", parts[0]);
		// Short enough for 1.8.9's card: "Right Shift" never splits over two lines.
		assertTrue(parts[0].length() <= 22, parts[0]);
		assertTrue(parts[1].contains("pause menu"));
		// Two lines of 1.8.9's card at most (about 25 characters each): never cut short with "...".
		assertTrue(parts[1].length() <= 50, parts[1]);
	}
}

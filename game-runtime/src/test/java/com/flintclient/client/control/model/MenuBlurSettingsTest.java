package com.flintclient.client.control.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.mods.VisualMods.MenuBlur;
import org.junit.jupiter.api.Test;

/** Menu Blur on 1.8.9: it eases in as a screen opens, and inventories can blur fully, by half or not at all. */
class MenuBlurSettingsTest {
	@Test
	void theBlurEasesInOverItsFirstMoments() {
		assertEquals(0, MenuBlur.fadeIn(0), 1e-6);
		float early = MenuBlur.fadeIn(30);
		float later = MenuBlur.fadeIn(100);
		assertTrue(early > 0 && early < later && later < 1, early + " " + later);
		assertEquals(1, MenuBlur.fadeIn(MenuBlur.FADE_IN_MS), 1e-6);
		assertEquals(1, MenuBlur.fadeIn(10_000), 1e-6);
	}

	@Test
	void newSettingsKeepTodaysBlur() {
		ModuleState state = new ModuleState(MenuBlur.DESCRIPTOR);
		assertEquals(0, state.integer(MenuBlur.FADE_TIME), "no fade of its own until asked");
		assertEquals(MenuBlur.EASE_OUT, state.option(MenuBlur.EASING));
		assertFalse(state.bool(MenuBlur.GRADIENT));
		assertEquals("", state.text(MenuBlur.EXCLUDED));
	}

	@Test
	void theFadeInRunsOverItsTimeWithItsEasing() {
		assertEquals(1, MenuBlur.fadeIn(0, 0, MenuBlur.EASE_OUT), 1e-6, "0 ms: no fade");
		for (int easing = 0; easing < 4; easing++) {
			assertEquals(0, MenuBlur.fadeIn(0, 400, easing), 1e-6);
			assertEquals(1, MenuBlur.fadeIn(400, 400, easing), 1e-6);
			float a = MenuBlur.fadeIn(100, 400, easing);
			float b = MenuBlur.fadeIn(300, 400, easing);
			assertTrue(a > 0 && a < b && b < 1, easing + ": " + a + " " + b);
		}
		assertEquals(0.5F, MenuBlur.fadeIn(200, 400, MenuBlur.EASE_LINEAR), 1e-6);
		assertTrue(MenuBlur.fadeIn(100, 400, MenuBlur.EASE_OUT) > 0.25F, "ease out starts fast");
		assertTrue(MenuBlur.fadeIn(100, 400, MenuBlur.EASE_IN) < 0.25F, "ease in starts slow");
		assertEquals(0.5F, MenuBlur.fadeIn(200, 400, MenuBlur.EASE_IN_OUT), 1e-6);
		// 1.8.9's own fade (a Fade-in time of 0 keeps it there) is the same curve as before.
		assertEquals(MenuBlur.fadeIn(60), MenuBlur.fadeIn(60, (int) MenuBlur.FADE_IN_MS, MenuBlur.EASE_OUT), 1e-6);
	}

	@Test
	void theNeverBlurListMatchesNamesTitlesAndKinds() {
		assertFalse(MenuBlur.excluded("", "PauseScreen", "Game Menu", false, true));
		assertTrue(MenuBlur.excluded("pause", "class_433", "Game Menu", false, true), "the pause menu by kind");
		assertTrue(MenuBlur.excluded(" Options , chat", "OptionsScreen", "Options", false, false));
		assertTrue(MenuBlur.excluded("game menu", "class_433", "Game Menu", false, false), "by title, any case");
		assertTrue(MenuBlur.excluded("inventory", "class_490", "Crafting", true, false), "every inventory by kind");
		assertTrue(MenuBlur.excluded("chest", "ContainerScreen", "Large Chest", true, false));
		assertFalse(MenuBlur.excluded("chest, ,", "InventoryScreen", "Crafting", true, false));
	}

	@Test
	void theGradientsOpacityFadesWithTheBlur() {
		assertEquals(0xFFFF7A00, MenuBlur.gradientColor(0xFF7A00, 100, 1));
		assertEquals(0, MenuBlur.gradientColor(0xFF7A00, 100, 0) >>> 24);
		assertEquals(Math.round(50 * 2.55F), MenuBlur.gradientColor(0x000000, 50, 1) >>> 24);
	}

	@Test
	void inventoriesFollowTheirOwnChoice() {
		assertEquals(0, new ModuleState(MenuBlur.DESCRIPTOR).option(MenuBlur.INVENTORIES), "Full until asked: as before");
		assertEquals(6, MenuBlur.forScreen(6, false, MenuBlur.INVENTORIES_OFF), 1e-6, "other screens keep the amount");
		assertEquals(6, MenuBlur.forScreen(6, true, 0), 1e-6);
		assertEquals(3, MenuBlur.forScreen(6, true, MenuBlur.INVENTORIES_HALF), 1e-6);
		assertEquals(0, MenuBlur.forScreen(6, true, MenuBlur.INVENTORIES_OFF), 1e-6);
	}
}
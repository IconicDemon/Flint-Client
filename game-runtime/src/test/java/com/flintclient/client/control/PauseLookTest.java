package com.flintclient.client.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The pause menu's New UI / Old UI choice (1.9.1 "New vs Old"): exactly one of the two looks, the New UI by default. */
class PauseLookTest {
	@AfterEach
	void backToNew() {
		LookChoice.setForTest(Set.of());
	}

	@Test
	void newUiByDefault() {
		LookChoice.setForTest(Set.of());
		assertFalse(PauseLook.old());
		assertTrue(PauseLook.strip(PauseLook.old()));
		assertFalse(PauseLook.vanillaSwitch(PauseLook.old()));
		// Flint's own pause screen never takes Minecraft's place with the New UI, whatever the saved pause choice says.
		assertFalse(PauseLook.flintScreen(false, true, false, false));
		assertFalse(PauseLook.flintScreen(false, true, true, false));
	}

	@Test
	void oldUiFromTheLaunchConfig() {
		assertEquals(EnumSet.of(LookChoice.Part.PAUSE), LookChoice.parse("{\"ui\":{\"look\":{\"pause\":\"old\",\"title\":\"new\"}}}"));
		LookChoice.setForTest(Set.of(LookChoice.Part.PAUSE));
		assertTrue(PauseLook.old());
		assertFalse(PauseLook.strip(true));
		assertTrue(PauseLook.vanillaSwitch(true));
	}

	@Test
	void otherPartsLeaveThePauseMenuNew() {
		LookChoice.setForTest(EnumSet.complementOf(EnumSet.of(LookChoice.Part.PAUSE)));
		assertFalse(PauseLook.old());
	}

	@Test
	void oldUiShowsFlintsPauseScreenOnlyForMinecraftsMenuWhileKept() {
		assertTrue(PauseLook.flintScreen(true, true, false, false));
		// Another screen (or the F3 + Esc pause), the player keeping Minecraft's menu, or a failure this session: Minecraft's.
		assertFalse(PauseLook.flintScreen(true, false, false, false));
		assertFalse(PauseLook.flintScreen(true, true, true, false));
		assertFalse(PauseLook.flintScreen(true, true, false, true));
	}

	@Test
	void neverBothStripAndSwitch() {
		for (boolean old : new boolean[] {false, true}) {
			assertTrue(PauseLook.strip(old) != PauseLook.vanillaSwitch(old));
		}
	}
}

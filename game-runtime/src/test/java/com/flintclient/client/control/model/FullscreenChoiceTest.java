package com.flintclient.client.control.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Graphics › Fullscreen mode: one choice over Minecraft's Fullscreen and Flint's Borderless switch. */
class FullscreenChoiceTest {
	@Test
	void theTwoSwitchesReadAsOneChoice() {
		assertEquals(FullscreenChoice.WINDOWED, FullscreenChoice.of(false, true));
		assertEquals(FullscreenChoice.WINDOWED, FullscreenChoice.of(false, false));
		assertEquals(FullscreenChoice.BORDERLESS, FullscreenChoice.of(true, true));
		assertEquals(FullscreenChoice.EXCLUSIVE, FullscreenChoice.of(true, false));
	}

	@Test
	void eachChoiceSetsBothSwitches() {
		assertFalse(FullscreenChoice.fullscreen(FullscreenChoice.WINDOWED));
		assertTrue(FullscreenChoice.fullscreen(FullscreenChoice.BORDERLESS));
		assertTrue(FullscreenChoice.fullscreen(FullscreenChoice.EXCLUSIVE));
		assertTrue(FullscreenChoice.borderless(FullscreenChoice.BORDERLESS, false));
		assertFalse(FullscreenChoice.borderless(FullscreenChoice.EXCLUSIVE, true));
		// Windowed keeps the kind chosen last, so the next F11 makes it.
		assertTrue(FullscreenChoice.borderless(FullscreenChoice.WINDOWED, true));
		assertFalse(FullscreenChoice.borderless(FullscreenChoice.WINDOWED, false));
		for (int choice = FullscreenChoice.WINDOWED; choice <= FullscreenChoice.EXCLUSIVE; choice++) {
			if (choice != FullscreenChoice.WINDOWED) {
				assertEquals(choice, FullscreenChoice.of(FullscreenChoice.fullscreen(choice), FullscreenChoice.borderless(choice, false)));
			}
		}
	}

	@Test
	void theRowListsTheThreeKinds() {
		assertEquals(3, VideoOptions.FULLSCREEN_MODE.size());
		assertEquals("Windowed", VideoOptions.FULLSCREEN_MODE.labels().get(FullscreenChoice.WINDOWED));
		assertEquals("Exclusive", VideoOptions.FULLSCREEN_MODE.labels().get(FullscreenChoice.EXCLUSIVE));
		assertEquals(FullscreenChoice.WINDOWED, VideoOptions.FULLSCREEN_MODE.defaultValue());
	}
}

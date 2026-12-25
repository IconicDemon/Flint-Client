package com.flintclient.client.ui.screen;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** 1.9.1 New vs Old: the title screen's look picks the menu shown. */
class TitleLookTest {
	@Test
	void theNewUiIsTheDefault() {
		assertFalse(TitleLook.showsOld(false, true), "New UI picked (or nothing picked): the 1.0.9 menu");
		assertFalse(TitleLook.showsOld(false, false));
	}

	@Test
	void theOldUiShowsTheEarlierMenu() {
		assertTrue(TitleLook.showsOld(true, true), "Old UI picked: the 1.0.8 menu");
	}

	@Test
	void anOldMenuThatDoesNotFitFallsBackToTheNewOne() {
		assertFalse(TitleLook.showsOld(true, false), "the Old UI's menu failed on this Minecraft: the New UI's menu, never none");
	}
}

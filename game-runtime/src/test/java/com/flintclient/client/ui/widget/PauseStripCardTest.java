package com.flintclient.client.ui.widget;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The pause menu's Friends card lines up with the menu's first button, never its title line, at every GUI scale. */
class PauseStripCardTest {
	@Test
	void firstButtonIsAWideButtonNotTheTitle() {
		// 5120 x 1440 at GUI 6: 853 units wide. 26.x's "Game Menu" title is a text widget about 50 x 9 at y 40; Back to Game is
		// 204 x 20 (fit review 12-22: the card went level with the title there).
		float gui = 5120 / 6.0F;
		assertFalse(PauseStrip.firstButton(new int[] {402, 40, 50, 9}, gui), "the title line");
		assertTrue(PauseStrip.firstButton(new int[] {324, 68, 204, 20}, gui), "Back to Game");
		assertTrue(PauseStrip.firstButton(new int[] {324, 92, 98, 20}, gui), "a half-width button");
		assertFalse(PauseStrip.firstButton(new int[] {380, 116, 20, 20}, gui), "an icon button");
		// 1.20 to 1.21.1: the title is a widget across the whole screen.
		assertFalse(PauseStrip.firstButton(new int[] {0, 40, 853, 9}, gui), "a full-width title widget");
		assertFalse(PauseStrip.firstButton(new int[] {0, 40, 853, 20}, gui), "anything nearly the screen's width");
		assertFalse(PauseStrip.firstButton(null, gui));
		assertFalse(PauseStrip.firstButton(new int[] {1, 2}, gui));
		// The same boxes count the same at every GUI scale (the old test was in menu units and changed with the scale).
		for (int scale = 1; scale <= 6; scale++) {
			float w = 1920.0F / scale;
			assertTrue(PauseStrip.firstButton(new int[] {Math.round(w / 2 - 102), 60, 204, 20}, w), "Back to Game at GUI " + scale);
			assertFalse(PauseStrip.firstButton(new int[] {Math.round(w / 2 - 25), 40, 50, 9}, w), "the title at GUI " + scale);
		}
	}
}

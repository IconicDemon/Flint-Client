package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class RowDescriptionTest {
	@Test
	void aLongDescriptionFallsBackToItsWholeFirstSentence() {
		// Shown when the whole text needs more than two lines: never a cut word, never a "…".
		assertEquals("The frame around the slots.",
			RowFactory.SettingRow.firstSentence("The frame around the slots. Hotbar: Minecraft's; Rounded corners: the menu's."));
	}

	@Test
	void oneSentenceHasNoShorterForm() {
		assertNull(RowFactory.SettingRow.firstSentence("Boots first instead of the helmet, and the items before the armor"));
		assertNull(RowFactory.SettingRow.firstSentence("Ends with a period."));
	}
}

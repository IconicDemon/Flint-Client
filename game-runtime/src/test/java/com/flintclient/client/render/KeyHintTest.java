package com.flintclient.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class KeyHintTest {
	@Test
	void keyNamesAreShortAndReadable() {
		assertEquals("RShift", KeyHint.shortName("Right Shift"));
		assertEquals("RShift", KeyHint.shortName("RIGHT_SHIFT"));
		assertEquals("LCtrl", KeyHint.shortName("Left Control"));
		assertEquals("RAlt", KeyHint.shortName("Right Alt"));
		assertEquals("M", KeyHint.shortName("m"));
		assertEquals("F6", KeyHint.shortName("F6"));
		assertEquals("PgUp", KeyHint.shortName("Page Up"));
		assertEquals("Num 5", KeyHint.shortName("Keypad 5"));
		assertEquals("Mouse Button", KeyHint.shortName("Mouse Button"));
		assertEquals("?", KeyHint.shortName(""));
		assertTrue(KeyHint.shortName("A Very Long Key Name Indeed").length() <= KeyHint.MAX_KEY);
	}

	@Test
	void aboutHalfTheGuiScale() {
		assertEquals(1, KeyHint.unit(0));
		assertEquals(1, KeyHint.unit(1));
		assertEquals(1, KeyHint.unit(2));
		assertEquals(2, KeyHint.unit(3));
		assertEquals(2, KeyHint.unit(4));
		assertEquals(3, KeyHint.unit(6));
		assertEquals(30, KeyHint.height(2), "30 pixels tall at 1080p's usual GUI scale");
	}

	@Test
	void theWidthAddsUp() {
		int unit = 2;
		int key = 30 * unit;
		int label = 50 * unit;
		assertEquals(key + 2 * KeyHint.KEY_PAD * unit + (KeyHint.INSET + KeyHint.GAP + KeyHint.END) * unit + label, KeyHint.width(key, label, unit));
		assertTrue(KeyHint.keyOnlyWidth(key, unit) < KeyHint.width(key, label, unit));
	}
}

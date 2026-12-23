package com.flintclient.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class KeyHintTest {
	@Test
	void keyNamesAreWrittenOutInFull() {
		assertEquals("Right Shift", KeyHint.fullName("Right Shift"));
		assertEquals("Right Shift", KeyHint.fullName("RIGHT_SHIFT"));
		assertEquals("Right Shift", KeyHint.fullName("right shift"));
		assertEquals("Left Control", KeyHint.fullName("Left Control"));
		assertEquals("M", KeyHint.fullName("m"));
		assertEquals("F6", KeyHint.fullName("F6"));
		assertEquals("Keypad 5", KeyHint.fullName("Keypad 5"));
		assertEquals("Mouse Button 4", KeyHint.fullName("Mouse Button 4"));
	}

	@Test
	void noKeyIsNothing() {
		assertEquals("", KeyHint.fullName(null));
		assertEquals("", KeyHint.fullName(" "));
		assertEquals("", KeyHint.fullName("Not bound"));
	}

	@Test
	void aVeryLongNameIsCutShort() {
		assertTrue(KeyHint.fullName("A Very Long Key Name Indeed For A Toast").length() <= KeyHint.MAX_KEY);
	}
}

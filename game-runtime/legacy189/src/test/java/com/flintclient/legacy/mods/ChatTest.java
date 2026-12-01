package com.flintclient.legacy.mods;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.mods.UtilityMods;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;

/** Custom Chat's 1.8.9 logic: timestamps, scrollback, mentions, the slide's easing. */
class ChatTest {
	@Test
	void timestampsInTheThreeFormats() {
		LocalTime t = LocalTime.of(14, 5, 9);
		assertEquals("[14:05]", Chat.stamp(0, t));
		assertEquals("[2:05 PM]", Chat.stamp(1, t));
		assertEquals("[14:05:09]", Chat.stamp(2, t));
		assertEquals("[09:00]", Chat.stamp(0, LocalTime.of(9, 0)));
	}

	@Test
	void timestampsInTheThreeBracketStyles() {
		LocalTime t = LocalTime.of(14, 5, 9);
		assertEquals("[14:05]", Chat.stamp(0, 0, t));
		assertEquals("(2:05 PM)", Chat.stamp(1, 1, t));
		assertEquals("14:05:09", Chat.stamp(2, 2, t));
		assertEquals(0, Chat.stampAt("(14:05) §rhi", "(14:05) "));
	}

	@Test
	void theTimestampIsFoundAfterColourCodesOnly() {
		assertEquals(0, Chat.stampAt("[14:05] \u00a7rhi", "[14:05] "));
		assertEquals(4, Chat.stampAt("\u00a7r\u00a77[14:05] \u00a7rhi", "[14:05] "));
		assertEquals(-1, Chat.stampAt("x[14:05] hi", "[14:05] "));
		assertEquals(-1, Chat.stampAt("\u00a7r", "[14:05] "));
	}

	@Test
	void scrollbackChoices() {
		assertEquals(100, Chat.limit(0, 100));
		assertEquals(500, Chat.limit(1, 100));
		assertEquals(1000, Chat.limit(2, 100));
		assertEquals(5000, Chat.limit(3, 100));
		assertEquals(1, (int) UtilityMods.Chat.HISTORY.defaultValue(), "the modern default (500) is kept");
	}

	@Test
	void mentionsAreWholeWords() {
		assertTrue(Chat.mentionsMe("hey FlintQA, gg", "FlintQA"));
		assertTrue(Chat.mentionsMe("flintqa", "FlintQA"));
		assertFalse(Chat.mentionsMe("FlintQA2 joined", "FlintQA"));
		assertFalse(Chat.mentionsMe("xFlintQA", "FlintQA"));
		assertFalse(Chat.mentionsMe("anything", ""));
	}

	@Test
	void theSlideEasesOut() {
		assertEquals(0, Chat.easeOut(0), 1e-6);
		assertEquals(1, Chat.easeOut(1), 1e-6);
		assertTrue(Chat.easeOut(0.5F) > 0.5F);
	}
}

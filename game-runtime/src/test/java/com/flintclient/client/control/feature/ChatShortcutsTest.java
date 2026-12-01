package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.mods.UtilityMods;
import org.junit.jupiter.api.Test;

/** Chat Shortcuts: nothing changes by default; whole words only; a command's arguments stay as typed. */
class ChatShortcutsTest {
	private static final String SPEC = "brb=be right back; ty=thank you;/l=/lobby;bad entry;=x;y=";

	@Test
	void emptyByDefaultSendsAsTyped() {
		assertEquals("", UtilityMods.Chat.SHORTCUTS.defaultValue());
		String line = "brb in a sec";
		assertSame(line, ChatShortcuts.expand(line, ""));
		assertSame(line, ChatShortcuts.expand(line, "   "));
	}

	@Test
	void wholeWordsGrow() {
		assertEquals("be right back in a sec", ChatShortcuts.expand("brb in a sec", SPEC));
		assertEquals("ok thank you", ChatShortcuts.expand("ok TY", SPEC));
		assertEquals("brbx tyty", ChatShortcuts.expand("brbx tyty", SPEC));
		assertEquals(3, ChatShortcuts.parse(SPEC).size());
	}

	@Test
	void commandsOnlyByName() {
		assertEquals("/lobby", ChatShortcuts.expand("/l", SPEC));
		assertEquals("/lobby brb", ChatShortcuts.expand("/l brb", SPEC));
		assertEquals("/msg Notch brb", ChatShortcuts.expand("/msg Notch brb", SPEC));
		assertEquals("go to /l now", ChatShortcuts.expand("go to /l now", SPEC));
	}

	@Test
	void neverPastTheChatLimit() {
		String spec = "x=" + "a".repeat(200);
		assertTrue(ChatShortcuts.expand("x x", spec).length() <= ChatShortcuts.MAX_MESSAGE);
	}
}

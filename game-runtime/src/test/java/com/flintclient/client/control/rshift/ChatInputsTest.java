package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The in-game chat rebuilds its rows only when what they're made from changed. */
class ChatInputsTest {
	@Test
	void unchangedInputsRebuildNothingAndAnyChangeRebuilds() {
		ChatInputs inputs = new ChatInputs();
		Object chat = List.of("a");
		assertTrue(inputs.changed(chat, 3, 10, 0), "the first frame");
		assertFalse(inputs.changed(chat, 3, 10, 0), "the same frame again");
		assertTrue(inputs.changed(chat, 4, 10, 0), "a number changed");
		assertFalse(inputs.changed(chat, 4, 10, 0));
		assertTrue(inputs.changed(List.of("a"), 4, 10, 0), "a new chat from a sync, even an equal one");
		assertTrue(inputs.changed(null, 4, 10, 0), "no chat");
		assertFalse(inputs.changed(null, 4, 10, 0));
		inputs.reset();
		assertTrue(inputs.changed(null, 4, 10, 0), "another friend's chat");
	}
}

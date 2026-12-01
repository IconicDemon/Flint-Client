package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Chat's Keep unsent text: kept on close, back on the next open, gone once sent or after Escape twice. */
class ChatDraftsTest {
	@Test
	void closingKeepsTextAndTheNextOpenTakesIt() {
		ChatDrafts drafts = new ChatDrafts();
		drafts.closed("hello the", 1_000);
		assertEquals("hello the", drafts.draft());
		assertEquals("hello the", drafts.restore(""));
		// Taken: a second open (or a resize) doesn't bring it back again.
		assertNull(drafts.restore(""));
	}

	@Test
	void sendingClearsIt() {
		ChatDrafts drafts = new ChatDrafts();
		drafts.closed("typo", 1_000);
		assertEquals("typo", drafts.restore(""));
		drafts.sent("typo fixed");
		// The box still holds the sent line as the screen closes: it isn't kept.
		drafts.closed("typo fixed", 2_000);
		assertEquals("", drafts.draft());
		assertNull(drafts.restore(""));
	}

	@Test
	void emptyOrBareSlashIsNotKept() {
		ChatDrafts drafts = new ChatDrafts();
		drafts.closed("   ", 1_000);
		assertEquals("", drafts.draft());
		drafts.closed("/", 2_000);
		assertEquals("", drafts.draft());
	}

	@Test
	void commandsKeepTheirSlash() {
		ChatDrafts drafts = new ChatDrafts();
		drafts.closed("/gamemode crea", 1_000);
		// Opened with the command key: the command comes back, slash and all.
		assertEquals("/gamemode crea", drafts.restore("/"));
		drafts.closed("/tp 0 64", 2_000);
		assertEquals("/tp 0 64", drafts.restore(""));
	}

	@Test
	void aMessageWaitsWhenChatOpensAsACommand() {
		ChatDrafts drafts = new ChatDrafts();
		drafts.closed("see you", 1_000);
		assertNull(drafts.restore("/"));
		// Chat opened with text of its own (a clicked suggestion) is left alone too.
		assertNull(drafts.restore("/msg Steve "));
		assertEquals("see you", drafts.restore(""));
	}

	@Test
	void escapeTwiceDiscardsIt() {
		ChatDrafts drafts = new ChatDrafts();
		drafts.escape(1_000);
		drafts.closed("never mind", 1_010);
		assertTrue(drafts.secondEscape(1_300));
		assertEquals("", drafts.draft());
		assertFalse(drafts.secondEscape(1_350), "used up");
	}

	@Test
	void aLateSecondEscapeOrOneWithoutEscapeKeepsIt() {
		ChatDrafts drafts = new ChatDrafts();
		drafts.escape(1_000);
		drafts.closed("later", 1_010);
		assertFalse(drafts.secondEscape(1_010 + ChatDrafts.SECOND_ESCAPE_MS + 1));
		assertEquals("later", drafts.draft());
		// Closed some other way (a screen took chat's place): no Escape armed it.
		ChatDrafts other = new ChatDrafts();
		other.escape(1_000);
		other.closed("kept", 5_000);
		assertFalse(other.secondEscape(5_100));
		assertEquals("kept", other.draft());
	}

	@Test
	void clearForgetsAll() {
		ChatDrafts drafts = new ChatDrafts();
		drafts.escape(1_000);
		drafts.closed("x", 1_000);
		drafts.clear();
		assertEquals("", drafts.draft());
		assertFalse(drafts.secondEscape(1_100));
	}
}

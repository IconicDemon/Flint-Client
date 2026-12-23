package com.flintclient.client.module.news;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import org.junit.jupiter.api.Test;

/** What's new (the Utilities row and its dot) reads the running build's version, never an older release's. */
class WhatsNewPickTest {
	private static WhatsNew.Note note(String version) {
		return WhatsNew.Note.of(version, "2026-12-20", "t", "s", List.of(), List.of());
	}

	private static final List<WhatsNew.Note> NOTES = List.of(note("1.0.9"), note("1.0.8"), note("1.0.7"));

	@Test
	void theRunningBuildsOwnNotes() {
		assertEquals("1.0.9", WhatsNew.pick(NOTES, "1.0.9").version());
		assertEquals("1.0.8", WhatsNew.pick(NOTES, "1.0.8").version());
	}

	@Test
	void aBuildWhoseNotesComeFirstInTheFileStillGetsItsOwn() {
		List<WhatsNew.Note> older = List.of(note("1.0.8"), note("1.0.9"));
		assertEquals("1.0.9", WhatsNew.pick(older, "1.0.9").version(), "never 1.0.8 on a 1.0.9 build");
	}

	@Test
	void anUnknownBuildGetsTheNewestAndNoneGetsNothing() {
		assertEquals("1.0.9", WhatsNew.pick(NOTES, "1.1.0-dev").version());
		assertNull(WhatsNew.pick(List.of(), "1.0.9"));
	}
}

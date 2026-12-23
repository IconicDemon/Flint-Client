package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Partnered servers with nothing to list say why in quiet words: a Store with zero partners is "none yet", never an error. */
class DiscoverWordsTest {
	@Test
	void aStoreWithNoPartnersIsNoneYetNotAnErrorOrAWait() {
		// The production answer on 12-21: known, no problem, an empty list.
		assertSame(DiscoverWords.NONE_YET, DiscoverWords.state(false, true, false, true, false));
		String words = String.join(" ", DiscoverWords.NONE_YET).toLowerCase(java.util.Locale.ROOT);
		for (String alarm : new String[] {"error", "failed", "can't", "couldn't", "wrong", "loading", "…"}) {
			assertTrue(!words.contains(alarm), "no alarm or wait in the empty page: " + alarm);
		}
	}

	@Test
	void eachOtherReasonHasItsOwnWords() {
		assertSame(DiscoverWords.LOADING, DiscoverWords.state(false, true, false, false, false));
		assertSame(DiscoverWords.OFFLINE, DiscoverWords.state(false, true, false, true, true));
		assertSame(DiscoverWords.NO_LINK, DiscoverWords.state(false, false, false, false, false));
		assertSame(DiscoverWords.OLD_APP, DiscoverWords.state(false, true, true, false, false));
		assertSame(DiscoverWords.NO_MATCH, DiscoverWords.state(true, true, false, true, false));
	}
}

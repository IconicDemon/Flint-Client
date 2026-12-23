package com.flintclient.client.backdrop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The weak-machine note: one slow first build (a busy moment) isn't kept as the machine's verdict, two in a row are. */
class LiveEngineWeakTest {
	private static final String MACHINE = "12|amd64|Intel64 Family 6";

	@Test
	void oneSlowLaunchIsNotKeptAsWeak() {
		int launches = LiveEngine.weakCount(LiveEngine.weakNote(MACHINE, 1), MACHINE);
		assertEquals(1, launches);
		assertTrue(launches < LiveEngine.WEAK_LAUNCHES);
	}

	@Test
	void twoSlowLaunchesInARowAreKept() {
		assertTrue(LiveEngine.weakCount(LiveEngine.weakNote(MACHINE, 2), MACHINE) >= LiveEngine.WEAK_LAUNCHES);
	}

	@Test
	void anotherMachinesNoteCountsNothing() {
		assertEquals(0, LiveEngine.weakCount(LiveEngine.weakNote("4|amd64|other", 5), MACHINE));
	}

	@Test
	void anOldNoteWithoutACountIsOneLaunch() {
		assertEquals(1, LiveEngine.weakCount(MACHINE + "\n", MACHINE));
		assertEquals(0, LiveEngine.weakCount("", MACHINE));
		assertEquals(0, LiveEngine.weakCount(MACHINE + "\nnot a number\n", MACHINE));
	}
}

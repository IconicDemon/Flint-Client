package com.flintclient.client.backdrop;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** The first build's weak verdict: Live's own CPU cost, the clock only where the JVM can't measure CPU, and the ceiling. */
class LiveEngineBuildVerdictTest {
	private static final long S = 1_000_000_000L;

	@Test
	void aBusyMachineStretchesTheClockNotTheVerdict() {
		// 20 s on the clock (the game's start-up beside it) but 3 s of its own: fine.
		assertEquals(LiveEngine.BuildVerdict.OK, LiveEngine.buildVerdict(3 * S, 20 * S));
	}

	@Test
	void aSlowMachineIsWeakByItsOwnCost() {
		assertEquals(LiveEngine.BuildVerdict.WEAK, LiveEngine.buildVerdict(LiveEngine.WEAK_BUILD_NS + 1, 13 * S));
		// Even before a menu waits for it.
		assertEquals(LiveEngine.BuildVerdict.WEAK, LiveEngine.buildVerdict(LiveEngine.WEAK_BUILD_NS + 1, -1));
	}

	@Test
	void withoutThreadCpuTimeTheClockJudgesAt25Seconds() {
		assertEquals(LiveEngine.BuildVerdict.OK, LiveEngine.buildVerdict(-1, 20 * S));
		assertEquals(LiveEngine.BuildVerdict.OK, LiveEngine.buildVerdict(-1, LiveEngine.WEAK_WALL_NS));
		assertEquals(LiveEngine.BuildVerdict.WEAK, LiveEngine.buildVerdict(-1, LiveEngine.WEAK_WALL_NS + 1));
		// No menu waits yet: nothing to judge on the clock.
		assertEquals(LiveEngine.BuildVerdict.OK, LiveEngine.buildVerdict(-1, -1));
	}

	@Test
	void pastTheCeilingTheSessionGivesUpWithoutAWeakVerdict() {
		assertEquals(LiveEngine.BuildVerdict.CEILING, LiveEngine.buildVerdict(5 * S, LiveEngine.BUILD_CEILING_NS + 1));
		assertEquals(LiveEngine.BuildVerdict.OK, LiveEngine.buildVerdict(5 * S, LiveEngine.BUILD_CEILING_NS));
	}

	@Test
	void ownTimeIsTheDirectorsCpuAndThePoolsSharedOverItsThreads() {
		assertEquals(2 * S + 3 * S, LiveEngine.ownTime(2 * S, 30 * S, 10));
		assertEquals(4 * S, LiveEngine.ownTime(0, 4 * S, 0));
	}
}

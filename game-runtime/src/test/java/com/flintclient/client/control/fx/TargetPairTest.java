package com.flintclient.client.control.fx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class TargetPairTest {
	private static final long S = 1_000_000_000L;
	private final List<String> made = new ArrayList<>();
	private final List<String> freed = new ArrayList<>();
	private final TargetPair<String> pair = new TargetPair<>((w, h) -> {
		String t = w + "x" + h + "#" + made.size();
		made.add(t);
		return t;
	}, freed::add);

	@Test
	void aChangeMadeAheadIsASwap() {
		String a = pair.use(2400, 1350, 0);
		assertTrue(pair.made());
		assertTrue(pair.prewarm(3840, 2160, 1 * S));
		assertFalse(pair.prewarm(3840, 2160, 2 * S), "asked again: already there");
		String b = pair.use(3840, 2160, 3 * S);
		assertFalse(pair.made(), "the change frame makes nothing");
		assertEquals(2, made.size());
		// Back down: the previous target is still there.
		assertSame(a, pair.use(2400, 1350, 4 * S));
		assertFalse(pair.made());
		assertSame(b, pair.use(3840, 2160, 5 * S));
		assertEquals(0, freed.size());
	}

	@Test
	void unusedTargetsAreFreedAndAtMostTwoAreHeld() {
		pair.use(2400, 1350, 0);
		pair.use(2880, 1620, 1 * S);
		pair.use(3840, 2160, 2 * S);
		assertEquals(2, pair.held());
		assertEquals(1, freed.size());
		pair.tidy(20 * S, 10 * S);
		assertEquals(0, pair.held());
		assertEquals(3, freed.size());
		assertEquals(null, pair.current());
	}

	@Test
	void aPlanThatChangesItsMindMakesAtMostOneTargetEveryFiveSeconds() {
		long t = 0;
		for (int i = 0; i < 600; i++) {
			t += S / 120;
			pair.prewarm(i % 2 == 0 ? 3840 : 2880, i % 2 == 0 ? 2160 : 1620, t);
		}
		assertEquals(1, made.size(), "5 s of flip-flopping: one target made");
	}

	@Test
	void aTargetStillAskedForIsKept() {
		pair.prewarm(3840, 2160, 0);
		for (long t = 1; t <= 30; t++) {
			pair.prewarm(3840, 2160, t * S);
			pair.tidy(t * S, 10 * S);
		}
		assertEquals(1, pair.held());
		assertEquals(1, made.size());
	}
}

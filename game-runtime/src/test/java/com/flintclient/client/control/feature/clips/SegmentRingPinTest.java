package com.flintclient.client.control.feature.clips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Overlapping saves: a save's segments are pinned, so pruning (and a second save) never takes them away mid-join. */
class SegmentRingPinTest {
	private static SegmentRing ring(int seconds) {
		SegmentRing r = new SegmentRing();
		for (int i = 0; i < seconds; i++) {
			r.add(new SegmentRing.Segment(String.format("seg%06d.ts", i), i, i + 1));
		}
		return r;
	}

	@Test
	void pruneStopsAtThePinnedSegments() {
		SegmentRing r = ring(60);
		List<SegmentRing.Segment> first = r.pickAndPin(10, 40);
		assertEquals(30, first.size());
		// keep 20 s: everything ending before 40 would go, but the pinned save starts at 10
		List<SegmentRing.Segment> gone = r.prune(20);
		assertEquals(10, gone.size());
		assertEquals("seg000009.ts", gone.get(gone.size() - 1).file());
		assertTrue(r.pinned());
		r.unpin(first);
		assertFalse(r.pinned());
		assertEquals(29, r.prune(20).size());
	}

	@Test
	void overlappingSavesKeepEachOthersSegments() {
		SegmentRing r = ring(60);
		List<SegmentRing.Segment> first = r.pickAndPin(10, 40);
		// a second F8 three seconds later: it overlaps the first one's segments
		List<SegmentRing.Segment> second = r.pickAndPin(13, 43);
		assertEquals(30, second.size());
		r.unpin(first);
		// the second save still needs seg000013 on: nothing it uses is pruned
		List<SegmentRing.Segment> gone = r.prune(5);
		assertEquals(13, gone.size());
		assertEquals("seg000012.ts", gone.get(gone.size() - 1).file());
		for (SegmentRing.Segment s : second) {
			assertFalse(gone.contains(s));
		}
		r.unpin(second);
		assertFalse(r.pinned());
	}

	@Test
	void unpinningTwiceIsHarmless() {
		SegmentRing r = ring(10);
		List<SegmentRing.Segment> picked = r.pickAndPin(2, 5);
		r.unpin(picked);
		r.unpin(picked);
		assertFalse(r.pinned());
	}
}

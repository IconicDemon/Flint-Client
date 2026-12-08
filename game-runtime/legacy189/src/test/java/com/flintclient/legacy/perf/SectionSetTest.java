package com.flintclient.legacy.perf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The entity pass's per-frame section set answers exactly as a plain set would, through growth, clears and negative chunks. */
class SectionSetTest {
	@Test
	void answersAsAPlainSet() {
		SectionSet set = new SectionSet();
		Random r = new Random(189);
		for (int round = 0; round < 5; round++) {
			set.clear();
			Set<Long> plain = new HashSet<Long>();
			int n = 10 + round * 400;
			for (int i = 0; i < n; i++) {
				int x = r.nextInt(4000) - 2000, y = r.nextInt(16), z = r.nextInt(4000) - 2000;
				set.add(x, y, z);
				plain.add(SectionSet.key(x, y, z));
			}
			assertEquals(plain.size(), set.size());
			for (int i = 0; i < 20000; i++) {
				int x = r.nextInt(4000) - 2000, y = r.nextInt(16), z = r.nextInt(4000) - 2000;
				assertEquals(plain.contains(SectionSet.key(x, y, z)), set.contains(x, y, z));
			}
		}
	}

	@Test
	void neighboursAndFarChunksAreDistinct() {
		SectionSet set = new SectionSet();
		set.add(-1, 0, -1);
		set.add(1_874_999, 15, -1_875_000);
		assertTrue(set.contains(-1, 0, -1));
		assertFalse(set.contains(-1, 1, -1));
		assertFalse(set.contains(0, 0, -1));
		assertFalse(set.contains(-1, 0, 0));
		assertTrue(set.contains(1_874_999, 15, -1_875_000));
		set.clear();
		assertFalse(set.contains(-1, 0, -1));
		assertEquals(0, set.size());
	}

	@Test
	void theBoxAroundTheSectionsKeepsTheirEdgesAndLetsNothingElseIn() {
		SectionSet set = new SectionSet();
		assertFalse(set.contains(0, 0, 0), "an empty set holds nothing");
		assertFalse(set.contains(Integer.MIN_VALUE, 0, Integer.MAX_VALUE));
		set.add(-3, 2, 5);
		set.add(4, 9, -6);
		for (int[] in : new int[][] {{-3, 2, 5}, {4, 9, -6}}) {
			assertTrue(set.contains(in[0], in[1], in[2]), "the box's corners are inside it");
		}
		assertFalse(set.contains(0, 5, 0), "inside the box but never added");
		assertFalse(set.contains(-4, 2, 5));
		assertFalse(set.contains(5, 9, -6));
		assertFalse(set.contains(4, 10, -6));
		assertFalse(set.contains(-3, 1, 5));
		assertFalse(set.contains(-3, 2, 6));
		assertFalse(set.contains(4, 9, -7));
		set.clear();
		assertFalse(set.contains(-3, 2, 5), "a clear empties the box too");
		set.add(7, 0, 7);
		assertTrue(set.contains(7, 0, 7));
		assertFalse(set.contains(-3, 2, 5));
	}
}

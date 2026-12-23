package com.flintclient.client.ui.kit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class OpenCostTest {
	@Test
	void nothingSpentSaysNothing() {
		long[] before = OpenCost.snapshot();
		assertFalse(OpenCost.any(before));
		assertEquals("", OpenCost.since(before));
	}

	@Test
	void oneIsSingularAndMoreArePlural() {
		long[] before = OpenCost.snapshot();
		OpenCost.fontSet(1_500_000L, true);
		OpenCost.shape(250_000L);
		OpenCost.shape(250_000L);
		OpenCost.upload(100_000L);
		assertTrue(OpenCost.any(before));
		assertEquals("1 font set 1.5 ms, 2 shapes rasterised 0.5 ms, 1 upload 0.1 ms", OpenCost.since(before));
	}

	@Test
	void unpreparedFontSetsAreCountedApart() {
		long[] before = OpenCost.snapshot();
		OpenCost.fontSet(12_000_000L, false);
		OpenCost.fontSet(8_000_000L, false);
		assertEquals("2 unprepared font sets 20.0 ms", OpenCost.since(before));
		assertEquals(20_000_000L, OpenCost.nanosSince(before, OpenCost.FONTS_UNPREPARED));
		assertEquals(0L, OpenCost.nanosSince(before, OpenCost.FONTS));
	}

	@Test
	void aReusedSnapshotReadsTheSameAsAFreshOne() {
		long[] into = OpenCost.counters();
		OpenCost.snapshot(into);
		OpenCost.layout(3_000_000L);
		OpenCost.atlasTexture(2_000_000L);
		OpenCost.shapeReady(60_000L);
		OpenCost.glyph(400_000L);
		assertEquals("1 glyph 0.4 ms, 1 shape made ahead 0.1 ms, 1 atlas texture 2.0 ms, 1 layout 3.0 ms", OpenCost.since(into));
	}
}

package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.function.IntUnaryOperator;
import org.junit.jupiter.api.Test;

class PerfGraphTest {
	private static IntUnaryOperator readings(int... values) {
		return i -> values[i];
	}

	@Test
	void noReadingsDrawNothing() {
		assertTrue(Float.isNaN(PerfGraph.valueAt(0.5F, 0, 80, i -> 0)));
	}

	@Test
	void oneReadingIsAFlatLineAcrossTheWholeGraph() {
		for (float f = 0; f <= 1; f += 0.25F) {
			assertEquals(60, PerfGraph.valueAt(f, 1, 80, readings(60)), 0.001F);
		}
	}

	@Test
	void fewReadingsSpanTheWholeWidthWithTheFirstCarriedToTheLeftEdge() {
		// 3 of 80 so far: the left edge already has a value (the first reading), the right edge is the newest.
		IntUnaryOperator r = readings(100, 120, 140);
		assertEquals(100, PerfGraph.valueAt(0, 3, 80, r), 0.001F, "left edge: the first reading, not empty");
		assertEquals(100, PerfGraph.valueAt(0.5F, 3, 80, r), 0.001F, "flat until the readings take over");
		assertEquals(140, PerfGraph.valueAt(1, 3, 80, r), 0.001F, "right edge: the newest");
		// The last two slots of 80 hold 120 and 140: halfway between them is 130.
		float lastStep = 1.0F / 79;
		assertEquals(130, PerfGraph.valueAt(1 - lastStep / 2, 3, 80, r), 0.01F);
	}

	@Test
	void aFullHistoryUsesEveryReadingEdgeToEdge() {
		int[] values = new int[80];
		for (int i = 0; i < 80; i++) {
			values[i] = i * 2;
		}
		IntUnaryOperator r = readings(values);
		assertEquals(0, PerfGraph.valueAt(0, 80, 80, r), 0.001F);
		assertEquals(158, PerfGraph.valueAt(1, 80, 80, r), 0.001F);
		assertEquals(79, PerfGraph.valueAt(0.5F, 80, 80, r), 0.01F, "the middle of a straight ramp");
	}

	@Test
	void fractionsOutsideTheGraphAreClamped() {
		IntUnaryOperator r = readings(10, 20);
		assertEquals(10, PerfGraph.valueAt(-1, 2, 80, r), 0.001F);
		assertEquals(20, PerfGraph.valueAt(2, 2, 80, r), 0.001F);
	}
}

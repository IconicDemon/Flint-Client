package com.flintclient.client.control.rshift;

import java.util.function.IntUnaryOperator;

/**
 * Home's Performance graph, its sampling: the line always spans the whole graph, as many readings wide as the history keeps
 * ({@code size}), the newest at the right edge. While fewer have come in ({@code n}), the left part repeats the first (oldest)
 * one: a flat line that the readings take over as they arrive (fit review 12-22: with a few seconds of readings the line was
 * drawn only in the right third, the rest of the card empty). Pure, for tests.
 */
final class PerfGraph {
	private PerfGraph() {
	}

	/**
	 * The reading at {@code f} across the graph (0 its left edge, 1 its right), between the two nearest readings; NaN with none.
	 * {@code reading} gives reading {@code i}, 0 the oldest to {@code n - 1} the newest.
	 */
	static float valueAt(float f, int n, int size, IntUnaryOperator reading) {
		if (n <= 0) {
			return Float.NaN;
		}
		if (n == 1) {
			return reading.applyAsInt(0);
		}
		int slots = Math.max(n, size);
		// Where f falls among the readings, the missing ones (slots - n of them) at the left.
		float at = Math.max(0, Math.min(1, f)) * (slots - 1) - (slots - n);
		if (at <= 0) {
			return reading.applyAsInt(0);
		}
		int i = Math.min(n - 2, (int) at);
		float t = Math.min(1, at - i);
		return reading.applyAsInt(i) * (1 - t) + reading.applyAsInt(i + 1) * t;
	}

}

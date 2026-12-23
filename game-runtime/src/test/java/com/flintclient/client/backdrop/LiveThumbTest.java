package com.flintclient.client.backdrop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.function.IntUnaryOperator;
import org.junit.jupiter.api.Test;

/** The title's small copy kept through a world, and the saved faces' byte order undone. */
class LiveThumbTest {
	@Test
	void theCopyIsSmallAndAveraged() {
		// 4K: a factor of 6, 640 × 360, under 1 MB.
		int w = 3840;
		int h = 2160;
		LiveThumb.Picture p = LiveThumb.shrink(new int[w * h], w, h, LiveThumb.MAX_W);
		assertEquals(640, p.w());
		assertEquals(360, p.h());
		assertTrue(p.px().length * 4L < 1L << 20);
		// 1080p: a factor of 3; 32:9 keeps its shape.
		assertEquals(640, LiveThumb.shrink(new int[1920 * 1080], 1920, 1080, 640).w());
		LiveThumb.Picture wide = LiveThumb.shrink(new int[3840 * 1080], 3840, 1080, 640);
		assertEquals(640, wide.w());
		assertEquals(180, wide.h());
		// Each byte is its box's mean (rounded), whatever the byte order.
		int[] px = {0xFF000000, 0xFF0000FF, 0xFF00FF00, 0x00FFFFFF};
		LiveThumb.Picture one = LiveThumb.shrink(px, 2, 2, 1);
		assertEquals(1, one.w());
		assertEquals(0xBF408080, one.px()[0]);
		// Smaller than the cap: kept as it is.
		assertEquals(0x12345678, LiveThumb.shrink(new int[] {0x12345678}, 1, 1, 640).px()[0]);
	}

	@Test
	void aByteOrderIsUndone() {
		IntUnaryOperator same = p -> p;
		IntUnaryOperator rgba = p -> p << 8 | p >>> 24;
		IntUnaryOperator abgr = p -> p & 0xFF00FF00 | (p & 0xFF) << 16 | p >>> 16 & 0xFF;
		for (IntUnaryOperator layout : new IntUnaryOperator[] {same, rgba, abgr, Integer::reverseBytes}) {
			IntUnaryOperator back = LiveEngine.undo(layout);
			assertNotNull(back);
			for (int argb : new int[] {0xFF102030, 0x80FEDCBA, 0x00000001}) {
				assertEquals(argb, back.applyAsInt(layout.applyAsInt(argb)));
			}
		}
		// Not a reordering of bytes: no undo (the face is saved from the render thread's own copy instead).
		assertNull(LiveEngine.undo(p -> p ^ 0x00FF0000));
		assertNull(LiveEngine.undo(p -> 0));
	}
}

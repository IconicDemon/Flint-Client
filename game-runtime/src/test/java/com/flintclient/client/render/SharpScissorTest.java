package com.flintclient.client.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SharpScissorTest {
	private static final int WIN_W = 1920;
	private static final int WIN_H = 1080;
	/** 1920x1080 at GUI scale 2.5, drawn at 3. */
	private static final int BIG_W = 2304;
	private static final int BIG_H = 1296;

	@Test
	void aClipSetOnTheWindowIsScaledWhenTheTargetIsBound() {
		SharpScissor clip = new SharpScissor();
		clip.set(100, 200, 500, 300);
		int[] box = new int[4];
		assertTrue(clip.forTarget(true, BIG_W, BIG_H, WIN_W, WIN_H, box));
		assertArrayEquals(new int[] {120, 240, 600, 360}, box);
	}

	@Test
	void andGoesBackAsGivenWhenTheWindowIsBoundAgain() {
		SharpScissor clip = new SharpScissor();
		clip.set(100, 200, 500, 300);
		int[] box = new int[4];
		clip.forTarget(true, BIG_W, BIG_H, WIN_W, WIN_H, box);
		assertTrue(clip.forTarget(false, BIG_W, BIG_H, WIN_W, WIN_H, box));
		assertArrayEquals(new int[] {100, 200, 500, 300}, box);
	}

	@Test
	void switchingBackAndForthNeverDrifts() {
		SharpScissor clip = new SharpScissor();
		clip.set(33, 17, 401, 263);
		int[] first = new int[4];
		int[] box = new int[4];
		clip.forTarget(true, BIG_W, BIG_H, WIN_W, WIN_H, first);
		for (int i = 0; i < 10; i++) {
			clip.forTarget(false, BIG_W, BIG_H, WIN_W, WIN_H, box);
			clip.forTarget(true, BIG_W, BIG_H, WIN_W, WIN_H, box);
		}
		assertArrayEquals(first, box);
	}

	@Test
	void noClipNothingToSet() {
		SharpScissor clip = new SharpScissor();
		int[] box = new int[4];
		assertFalse(clip.forTarget(true, BIG_W, BIG_H, WIN_W, WIN_H, box));
		clip.set(1, 2, 3, 4);
		clip.clear();
		assertFalse(clip.forTarget(true, BIG_W, BIG_H, WIN_W, WIN_H, box));
	}

	@Test
	void touchingClipsStillTouchInTheTarget() {
		int[] a = SharpScissor.scale(0, 0, 333, 10, 1.2, 1.2, new int[4]);
		int[] b = SharpScissor.scale(333, 0, 333, 10, 1.2, 1.2, new int[4]);
		assertArrayEquals(new int[] {a[0] + a[2]}, new int[] {b[0]});
	}
}

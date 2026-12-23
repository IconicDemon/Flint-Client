package com.flintclient.client.backdrop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** F11 (fullscreen in and out): Live builds only for a window size that held, never for each size of the burst. */
class LiveResizeTest {
	private static final long MS = 1_000_000L;

	@Test
	void theFirstSizeIsTakenAtOnce() {
		LiveResize r = new LiveResize();
		assertTrue(r.offer(1280, 720, 0, false));
		assertEquals(1280, r.w());
		assertEquals(720, r.h());
		assertFalse(r.offer(1280, 720, 5 * MS, false));
	}

	@Test
	void aBurstOfSizesSettlesOnTheLastOnly() {
		LiveResize r = new LiveResize();
		r.offer(1280, 720, 0, false);
		// Fullscreen: a mode switch size, then the monitor's, a frame or two apart.
		assertFalse(r.offer(1282, 723, 1000 * MS, false));
		assertFalse(r.offer(1920, 1080, 1016 * MS, false));
		assertFalse(r.offer(1920, 1080, 1016 * MS + LiveResize.SETTLE - MS, false));
		assertEquals(1280, r.w());
		assertTrue(r.offer(1920, 1080, 1016 * MS + LiveResize.SETTLE, false));
		assertEquals(1920, r.w());
		assertEquals(1080, r.h());
	}

	@Test
	void goingBackBeforeItSettlesBuildsNothing() {
		LiveResize r = new LiveResize();
		r.offer(1280, 720, 0, false);
		assertFalse(r.offer(1920, 1080, 100 * MS, false));
		assertFalse(r.offer(1280, 720, 150 * MS, false));
		// The same size as before: the burst is over, and a later size starts its own wait.
		assertFalse(r.offer(1920, 1080, 1000 * MS, false));
		assertFalse(r.offer(1920, 1080, 1000 * MS + LiveResize.SETTLE / 2, false));
		assertEquals(1280, r.w());
	}

	@Test
	void withNothingShownTheSizeIsTakenAtOnce() {
		LiveResize r = new LiveResize();
		r.offer(1280, 720, 0, false);
		assertTrue(r.offer(1920, 1080, 10 * MS, true));
		assertEquals(1920, r.w());
	}
}

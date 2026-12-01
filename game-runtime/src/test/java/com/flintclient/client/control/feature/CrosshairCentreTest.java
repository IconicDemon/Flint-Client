package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** The crosshair sits on the window's true middle pixel, which the GUI's whole-unit middle misses at some sizes. */
class CrosshairCentreTest {
	@Test
	void commonSizesDontMove() {
		assertEquals(0, CrosshairCentre.shift(1920, 960), 1e-6);
		assertEquals(0, CrosshairCentre.shift(1920, 640), 1e-6);
		assertEquals(0, CrosshairCentre.shift(1080, 540), 1e-6);
		assertEquals(0, CrosshairCentre.shift(1080, 360), 1e-6);
		assertEquals(0, CrosshairCentre.shift(1080, 270), 1e-6);
	}

	@Test
	void oddGuiSizesMoveByWholePixels() {
		// 1366 at scale 2: 683 units, the middle at 341 units is pixel 682; the window's is 683, one pixel (half a unit) on.
		assertEquals(0.5, CrosshairCentre.shift(1366, 683), 1e-6);
		// 1600 at scale 3: 534 units (rounded up), middle 267 = pixel 801; the window's is 800, a pixel (a third of a unit) back.
		assertEquals(-1 / 3.0, CrosshairCentre.shift(1600, 534), 1e-5);
		// 900 high at scale 4: 225 units, middle 112 = pixel 448; the window's is 450.
		assertEquals(0.5, CrosshairCentre.shift(900, 225), 1e-6);
		assertEquals(0, CrosshairCentre.shift(0, 0));
	}
}
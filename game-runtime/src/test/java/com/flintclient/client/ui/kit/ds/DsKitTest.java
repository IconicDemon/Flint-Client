package com.flintclient.client.ui.kit.ds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The 1.0.9 kit's pure parts: direction A's easing curves and the theme tokens every screen reads. */
class DsKitTest {
	@AfterEach
	void backToOrange() {
		DsTheme.use("flint");
	}

	@Test
	void easingCurvesMatchDirectionA() {
		assertEquals(0.0F, DsMotion.easeOut(0), 1e-4F);
		assertEquals(1.0F, DsMotion.easeOut(1), 1e-4F);
		// cubic-bezier(0.16, 1, 0.3, 1) is well past half way at a quarter of the time.
		assertTrue(DsMotion.easeOut(0.25F) > 0.75F);
		// ease-in-out (0.65, 0, 0.35, 1) is symmetric about the middle.
		assertEquals(0.5F, DsMotion.easeInOut(0.5F), 2e-3F);
		assertEquals(1.0F - DsMotion.easeInOut(0.3F), DsMotion.easeInOut(0.7F), 2e-3F);
		// ease-in (0.4, 0, 1, 1) starts slowly.
		assertTrue(DsMotion.easeIn(0.25F) < 0.1F);
		float last = 0;
		for (int i = 1; i <= 100; i++) {
			float v = DsMotion.easeOut(i / 100.0F);
			assertTrue(v >= last - 1e-4F, "ease-out never goes back");
			last = v;
		}
	}

	@Test
	void motionStaysInsideTheRules() {
		assertTrue(DsMotion.STAGGER_MS <= 25);
		assertTrue(DsMotion.STAGGER_MAX <= 6);
		assertTrue(DsMotion.FAST >= 120 && DsMotion.SLOW <= 220 && DsMotion.PANEL <= 280);
	}

	@Test
	void everyThemeHasItsTokensAndSwitchesLive() {
		for (String id : DsTheme.ids()) {
			DsTheme.use(id);
			assertEquals(id, DsTheme.id());
			assertNotEquals(0, DsTheme.BG >>> 24, id + " background is opaque");
			assertNotEquals(DsTheme.BG, DsTheme.TEXT, id + " text differs from the background");
			assertNotEquals(DsTheme.ACCENT, DsTheme.focusRing(), id + " focus ring is not the accent");
		}
		DsTheme.use("icecream");
		assertTrue(DsTheme.light());
		int version = DsTheme.version();
		DsTheme.use("flint");
		assertEquals("ember", DsTheme.id());
		assertTrue(DsTheme.version() > version);
	}

	@Test
	void directionAUsesTheAppsRadii() {
		assertEquals(4, Ds.rControl(), 1e-4F);
		assertEquals(6, Ds.rCard(), 1e-4F);
	}

	@Test
	void stateFillsOverSeeThroughStaySeeThrough() {
		// Nothing over nothing is nothing (a chip at rest has no fill), not solid white.
		assertEquals(0, DsTheme.over(0x00FFFFFF, 0x00FFFFFF));
		// A tint over a tint stays see-through.
		assertTrue((DsTheme.over(0x20FFFFFF, 0x20FFFFFF) >>> 24) < 0x60);
		// Over an opaque surface the result is opaque, halfway for a half-alpha fill.
		int mixed = DsTheme.over(0xFF000000, 0x80FFFFFF);
		assertEquals(0xFF, mixed >>> 24);
		assertEquals(128, (mixed >> 16) & 0xFF, 1);
	}

	@Test
	void sliderReadsTypedNumbers() {
		assertEquals(1.5F, DsSlider.parse(" 1,5 "), 1e-6F);
		assertEquals(120F, DsSlider.parse("120 %"), 1e-6F);
		assertEquals(-3F, DsSlider.parse("-3"), 1e-6F);
		assertTrue(Float.isNaN(DsSlider.parse("abc")));
		assertTrue(Float.isNaN(DsSlider.parse("")));
	}
}

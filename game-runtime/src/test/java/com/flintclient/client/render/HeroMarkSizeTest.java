package com.flintclient.client.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * The title's hero mark and the kit top bar's mark are the brand vector rasterised at exactly the size they are drawn (lead 12-20):
 * one texel a device pixel, never a smaller picture scaled up (which blurs).
 */
class HeroMarkSizeTest {
	/** The title's hero mark, in title units ({@code MenuLayout.MARK_UNITS}). */
	private static final int HERO_UNITS = 32;
	/** The kit top bar's mark, in kit units ({@code Ds.ICON_20}). */
	private static final int BAR_UNITS = 20;

	@Test
	void theRasterIsTheDrawnSizeAtEveryGuiScale() {
		for (float gui : new float[] {1.5F, 2.0F, 2.5F, 3.0F, 4.0F}) {
			for (int units : new int[] {HERO_UNITS, BAR_UNITS}) {
				// What Canvas.px gives for the mark's height at this scale, and what Canvas.mark then draws: the raster's own size.
				int h = Math.round(units * gui);
				assertArrayEquals(new int[] {MaskAtlas.markWidth(h), h}, MaskAtlas.markRasterSize(h), "units " + units + " at GUI " + gui);
			}
		}
	}

	@Test
	void heroAt1080IsSixtyFourPixels() {
		assertEquals(64, MaskAtlas.markRasterSize(Math.round(HERO_UNITS * 2.0F))[1]);
	}

	@Test
	void theCreamCoreKeepsTheThemesFacets() {
		int[] ice = MaskAtlas.markColours(true, 0x123456, 0x654321, 0x2A2622);
		assertArrayEquals(new int[] {0x123456, 0x654321, 0xFEF3E2}, MaskAtlas.withCreamCore(ice));
	}
}

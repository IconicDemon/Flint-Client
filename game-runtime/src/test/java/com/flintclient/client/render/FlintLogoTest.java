package com.flintclient.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The logo's two looks (1.9.1 "New vs Old"): the words each one writes, and the Old watermark's 1.0.8 sizes. */
class FlintLogoTest {
	@Test
	void wordsPerLook() {
		assertEquals("Flint", FlintLogo.word(false));
		assertEquals("Client", FlintLogo.second(false));
		assertEquals("FLINT", FlintLogo.word(true));
		assertEquals("CLIENT", FlintLogo.second(true));
	}

	@Test
	void newIsTheDefault() {
		// No ui.look in the launch config: the New logo.
		assertEquals("Flint Client", FlintLogo.lockup());
		assertEquals(FlintFonts.UI_HEAVY, FlintLogo.heavyFace());
	}

	@Test
	void oldWatermarkIsTheEarlierLockup() {
		// 1.0.8's sizes: capitals 1.8 % and the mark 5 % of the height it sizes from (still capped by basisPx, the 1.0.9 fix).
		assertEquals(0.018F, Watermark.OLD_CAP);
		assertEquals(0.05F, Watermark.OLD_MARK);
		assertTrue(Watermark.basisPx(2160, 1) <= 540, "a 4K window at GUI 1 still sizes from 540 units");
	}
}

package com.flintclient.legacy.mods;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class GlintTest {
	@Test
	void eachModeGivesItsColour() {
		assertEquals(-1, Glint.colorOf(Glint.OFF, 0xFF0000, 0));
		assertEquals(-1, Glint.colorOf(Glint.DEFAULT, 0xFF0000, 0));
		assertEquals(0xFF0000, Glint.colorOf(Glint.CUSTOM, 0xFFFF0000, 0));
	}

	@Test
	void chromaGoesRoundTheWheelEverySixSeconds() {
		int start = Glint.colorOf(Glint.CHROMA, 0, 0);
		assertEquals(start, Glint.colorOf(Glint.CHROMA, 0, Glint.CHROMA_MILLIS));
		assertEquals(start, Glint.colorOf(Glint.CHROMA, 0, 5 * Glint.CHROMA_MILLIS));
		// A third of the way round: red to green.
		int third = Glint.colorOf(Glint.CHROMA, 0, Glint.CHROMA_MILLIS / 3);
		assertEquals(0xFF, third >> 8 & 255);
		assertEquals(0xFF, start >> 16 & 255);
	}

	@Test
	void greyKeepsBrightnessAndAlpha() {
		int[] px = {0x80402010, 0xFF8040CC, 0x00000000};
		Glint.grey(px);
		assertEquals(0x80404040, px[0]);
		assertEquals(0xFFCCCCCC, px[1]);
		assertEquals(0, px[2]);
	}
}

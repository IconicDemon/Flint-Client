package com.flintclient.legacy.mods;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Color Saturation on 1.8.9: free at its neutral settings, the same amounts as the newer lines. */
class ColorSaturation189Test {
	@Test
	void colorSaturationIsFreeAtItsNeutralSettings() {
		assertTrue(ColorSaturation.neutral(0, 0, 0, 0, false));
		assertFalse(ColorSaturation.neutral(0, 0, 0, 0, true));
		assertFalse(ColorSaturation.neutral(5, 0, 0, 0, false));
		assertFalse(ColorSaturation.neutral(0, -100, 0, 0, false));
		assertEquals(1F, ColorSaturation.amount(100));
		assertEquals(-1F, ColorSaturation.amount(-250));
		assertEquals(0.25F, ColorSaturation.amount(25));
	}
}

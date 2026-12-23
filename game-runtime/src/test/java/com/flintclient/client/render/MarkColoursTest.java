package com.flintclient.client.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class MarkColoursTest {
	private static final int PRESS = 0xFFC0506A;
	private static final int HOVER = 0xFFE07A90;
	private static final int DARK_INK = 0xFF2B2420;

	@Test
	void facetsFollowTheThemeAccent() {
		int[] c = MaskAtlas.markColours(false, PRESS, HOVER, 0xFFF1EEE9);
		assertEquals(0xC0506A, c[0], "the dark facet is the accent's pressed shade");
		assertEquals(0xE07A90, c[1], "the light facet is the accent's hover shade");
	}

	@Test
	void aDarkThemeKeepsTheBrandCreamCore() {
		assertArrayEquals(new int[] {0xC0506A, 0xE07A90, MaskAtlas.Logo.CORE}, MaskAtlas.markColours(false, PRESS, HOVER, 0xFFF1EEE9));
	}

	@Test
	void aLightThemeDrawsTheCoreInItsInkSoItNeverVanishes() {
		int[] c = MaskAtlas.markColours(true, PRESS, HOVER, DARK_INK);
		assertEquals(0x2B2420, c[2], "on Ice Cream the core is the theme's text colour, not cream");
	}

	private static int[] colours(com.flintclient.client.control.model.MenuTheme.Look look) {
		return MaskAtlas.markColoursFor(look == com.flintclient.client.control.model.MenuTheme.Look.FLINT, look.light(), look.accentPress,
			look.accentHover, look.ink);
	}

	@Test
	void everyLightThemeHasAnInkCoreNeverCream() {
		boolean anyLight = false;
		for (com.flintclient.client.control.model.MenuTheme.Look look : com.flintclient.client.control.model.MenuTheme.Look.values()) {
			if (!look.light()) {
				continue;
			}
			anyLight = true;
			int core = colours(look)[2];
			assertEquals(look.ink & 0xFFFFFF, core, look + ": the core is the theme's ink");
			int lum = (2126 * ((core >> 16) & 255) + 7152 * ((core >> 8) & 255) + 722 * (core & 255)) / 10000;
			org.junit.jupiter.api.Assertions.assertTrue(lum < 64, look + ": the core is dark, not cream (" + Integer.toHexString(core) + ")");
		}
		org.junit.jupiter.api.Assertions.assertTrue(anyLight, "Ice Cream is a light theme");
	}

	@Test
	void everyDarkThemeKeepsTheCreamCoreAndOrangeTheBrandFacets() {
		for (com.flintclient.client.control.model.MenuTheme.Look look : com.flintclient.client.control.model.MenuTheme.Look.values()) {
			if (!look.light()) {
				assertEquals(MaskAtlas.Logo.CORE, colours(look)[2], look.toString());
			}
		}
		int[] orange = colours(com.flintclient.client.control.model.MenuTheme.Look.FLINT);
		assertEquals(MaskAtlas.Logo.DARK, orange[0]);
		assertEquals(MaskAtlas.Logo.LIGHT, orange[1]);
	}

	@Test
	void theOrangeAccentOnALightThemeStillGetsAnInkCore() {
		assertEquals(0x2B2420, MaskAtlas.markColoursFor(true, true, PRESS, HOVER, DARK_INK)[2]);
	}
}

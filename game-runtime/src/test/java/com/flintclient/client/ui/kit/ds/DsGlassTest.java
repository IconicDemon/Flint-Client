package com.flintclient.client.ui.kit.ds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Glass: the surface roles see-through only while it draws, every theme readable, nothing changed with it off. */
class DsGlassTest {
	@AfterEach
	void solidAgain() {
		DsTheme.glassOff();
		DsTheme.use("ember");
	}

	@Test
	void glassMakesTheSurfacesSeeThroughAndPutsThemBackAfter() {
		for (String id : DsTheme.ids()) {
			DsTheme.use(id);
			int[] before = {DsTheme.RAIL, DsTheme.BG, DsTheme.SURFACE_1, DsTheme.SURFACE_2, DsTheme.SURFACE_3, DsTheme.SURFACE_4, DsTheme.WELL,
				DsTheme.DIM, DsTheme.TEXT, DsTheme.LINE, DsTheme.ACCENT};
			DsTheme.glassOn(true);
			assertTrue(DsTheme.glassDrawing(), id);
			for (int surface : new int[] {DsTheme.RAIL, DsTheme.BG, DsTheme.SURFACE_1, DsTheme.SURFACE_2, DsTheme.SURFACE_3, DsTheme.SURFACE_4}) {
				int a = surface >>> 24;
				assertTrue(a > 140 && a < 240, id + " surface alpha " + a);
			}
			// Same colours (frosted a touch on dark themes), only see-through; text, lines and the accent untouched; overlays solid again.
			assertEquals(DsTheme.mix(before[2], before[8], DsTheme.light() ? 0 : DsTheme.FROST_DARK) & 0xFFFFFF, DsTheme.SURFACE_1 & 0xFFFFFF, id);
			assertEquals(before[8], DsTheme.TEXT, id);
			assertEquals(before[9], DsTheme.LINE, id);
			assertEquals(before[10], DsTheme.ACCENT, id);
			assertEquals(DsTheme.mix(before[4], before[8], DsTheme.light() ? 0 : DsTheme.FROST_DARK) | 0xFF000000, DsTheme.solid(DsTheme.SURFACE_3), id);
			// The dim over the blurred game is lighter (the panels cover).
			assertTrue((DsTheme.DIM >>> 24) < (before[7] >>> 24), id);
			DsTheme.glassOff();
			assertFalse(DsTheme.glassDrawing(), id);
			int[] after = {DsTheme.RAIL, DsTheme.BG, DsTheme.SURFACE_1, DsTheme.SURFACE_2, DsTheme.SURFACE_3, DsTheme.SURFACE_4, DsTheme.WELL,
				DsTheme.DIM, DsTheme.TEXT, DsTheme.LINE, DsTheme.ACCENT};
			for (int i = 0; i < before.length; i++) {
				assertEquals(before[i], after[i], id + " role " + i);
			}
		}
	}

	@Test
	void overASharpGameGlassIsDenserAndTheDimStays() {
		DsTheme.use("ember");
		int dim = DsTheme.DIM;
		DsTheme.glassOn(true);
		int clear = DsTheme.SURFACE_1 >>> 24;
		DsTheme.glassOff();
		DsTheme.glassOn(false);
		assertTrue((DsTheme.SURFACE_1 >>> 24) > clear);
		assertEquals(dim, DsTheme.DIM);
	}

	@Test
	void offChangesNothing() {
		DsTheme.use("icecream");
		int s1 = DsTheme.SURFACE_1;
		assertEquals(s1, DsTheme.solid(s1));
		DsTheme.glassOff();
		assertEquals(s1, DsTheme.SURFACE_1);
	}

	@Test
	void aThemeChangeWhileGlassDrawsStartsSolid() {
		DsTheme.use("ember");
		DsTheme.glassOn(true);
		DsTheme.use("raspberry");
		assertFalse(DsTheme.glassDrawing());
		assertEquals(0xFF, DsTheme.SURFACE_1 >>> 24);
	}

	/**
	 * Body text keeps 4.5:1 and hints 3:1 wherever text sits (the rail, the page, a panel, a mod tile at its 0.92 or 0.95)
	 * over the worst blurred scene for the theme (white behind a dark theme, black behind a light one).
	 */
	@Test
	void textStaysReadableOnGlassInEveryTheme() {
		for (String id : DsTheme.ids()) {
			DsTheme.use(id);
			boolean light = DsTheme.light();
			DsTheme.glassOn(true);
			int scene = DsTheme.over(light ? 0xFF000000 : 0xFFFFFFFF, DsTheme.DIM);
			int[] surfaces = {DsTheme.RAIL, DsTheme.BG, DsTheme.SURFACE_1, DsTheme.SURFACE_2, DsTheme.alpha(DsTheme.SURFACE_1, light ? 0.95F : 0.92F)};
			String[] names = {"rail", "page", "panel", "raised panel", "tile"};
			int text2 = DsTheme.TEXT_2;
			int text3 = DsTheme.TEXT_3;
			DsTheme.glassOff();
			for (int i = 0; i < surfaces.length; i++) {
				int under = DsTheme.over(scene, surfaces[i]);
				double body = contrast(DsTheme.over(under, text2), under);
				double hint = contrast(DsTheme.over(under, text3), under);
				assertTrue(body >= 4.5, id + " secondary text on the " + names[i] + " " + body);
				assertTrue(hint >= 3.0, id + " hint text on the " + names[i] + " " + hint);
			}
		}
	}

	/**
	 * Glass on reads at a glance over a dark scene (r5 bar): a card over a dark grey game (#323232, blurred) differs from the
	 * solid card by more than 40 of 765 (the sum of the three channels), in every theme.
	 */
	@Test
	void glassOnIsClearlyDifferentFromSolidOverADarkScene() {
		for (String id : DsTheme.ids()) {
			DsTheme.use(id);
			int solid = DsTheme.SURFACE_1 | 0xFF000000;
			DsTheme.glassOn(true);
			int card = DsTheme.over(DsTheme.over(0xFF323232, DsTheme.DIM), DsTheme.SURFACE_1);
			DsTheme.glassOff();
			int diff = Math.abs(((card >> 16) & 0xFF) - ((solid >> 16) & 0xFF)) + Math.abs(((card >> 8) & 0xFF) - ((solid >> 8) & 0xFF))
				+ Math.abs((card & 0xFF) - (solid & 0xFF));
			assertTrue(diff > 40, id + " glass card differs from solid by " + diff + " of 765");
		}
	}

	private static double contrast(int a, int b) {
		double la = luminance(a);
		double lb = luminance(b);
		return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
	}

	private static double luminance(int argb) {
		return 0.2126 * channel(argb >> 16) + 0.7152 * channel(argb >> 8) + 0.0722 * channel(argb);
	}

	private static double channel(int c) {
		double v = (c & 0xFF) / 255.0;
		return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
	}
}

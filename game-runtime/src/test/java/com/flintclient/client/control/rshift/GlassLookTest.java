package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.control.model.MenuTheme;
import com.flintclient.client.render.Palette;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Theme › Appearance › Glass: off by default, the menu's colours untouched while it is off, its text readable on the glass in every
 * theme at every Menu transparency step over a hard scene (a bright one behind a dark look, a dark one behind a light look), its
 * blur strong enough to hide what is behind, and its tint as clear as each theme allows.
 */
class GlassLookTest {
	@AfterEach
	void solidAgain() {
		MenuStyle.glassColorsNow(false);
		MenuStyle.useSeeThrough(1, false);
		MenuStyle.computeColors(MenuTheme.Look.FLINT);
	}

	@Test
	void glassIsOffByDefaultAndKeptWithTheMenusSettings() {
		assertEquals(false, GameOptions.MENU_GLASS.defaultValue());
		assertTrue(GameOptions.ALL.contains(GameOptions.MENU_GLASS));
		assertTrue(Catalog.ON_THEME_PAGE.contains(GameOptions.MENU_GLASS));
	}

	@Test
	void offLeavesEveryColourAsItWas() {
		for (MenuTheme.Look look : MenuTheme.Look.values()) {
			MenuStyle.glassColorsNow(false);
			MenuStyle.computeColors(look);
			int[] before = {MenuStyle.CHIP, MenuStyle.CARD, MenuStyle.TILE, MenuStyle.SECTION_CARD, MenuStyle.NEUTRAL, MenuStyle.ENABLED,
				MenuStyle.TAB, MenuStyle.SEARCH, MenuStyle.HEADER_RULE};
			MenuStyle.glassColorsNow(true);
			MenuStyle.computeColors(look);
			MenuStyle.glassColorsNow(false);
			MenuStyle.computeColors(look);
			int[] after = {MenuStyle.CHIP, MenuStyle.CARD, MenuStyle.TILE, MenuStyle.SECTION_CARD, MenuStyle.NEUTRAL, MenuStyle.ENABLED,
				MenuStyle.TAB, MenuStyle.SEARCH, MenuStyle.HEADER_RULE};
			for (int i = 0; i < before.length; i++) {
				assertEquals(before[i], after[i], look + " colour " + i);
			}
		}
	}

	@Test
	void textReadsOnGlassInEveryThemeAtEveryStep() {
		List<String> failures = new ArrayList<>();
		for (MenuTheme.Look look : MenuTheme.Look.values()) {
			int behind = look.light() ? MenuStyle.GLASS_BACKDROP_DARK : MenuStyle.GLASS_BACKDROP;
			for (int percent = 0; percent <= 50; percent += 5) {
				MenuStyle.glassColorsNow(true);
				MenuStyle.computeColors(look);
				float alpha = MenuStyle.glassAlpha(percent, true, look);
				assertTrue(alpha >= MenuStyle.glassAlphaFor(percent, true, look.light()) - 1e-6, t0(look, percent) + "never thinner than asked");
				MenuStyle.useSeeThrough(alpha, true);
				MenuStyle.glassColorsNow(true);
				MenuStyle.computeColors(look);
				int sheet = Palette.over(Palette.withAlpha(MenuStyle.BG, MenuStyle.seeThrough()), behind);
				int card = Palette.over(MenuStyle.GLASS_LAYER_TOP, sheet);
				String t = look.label() + " at " + percent + "%: ";
				need(failures, t + "text on the sheet", MenuStyle.TEXT, sheet, 4.5);
				need(failures, t + "text on a card", MenuStyle.TEXT, card, 4.5);
				need(failures, t + "grey text on the sheet", MenuStyle.NEUTRAL, sheet, 4.5);
				need(failures, t + "grey text on a card", MenuStyle.NEUTRAL, card, 4.5);
			}
		}
		assertEquals(List.of(), failures);
	}

	@Test
	void glassTintAndBlur() {
		assertEquals(MenuStyle.GLASS_DARK, MenuStyle.glassAlphaFor(30, true, false), 1e-6);
		assertEquals(MenuStyle.GLASS_LIGHT, MenuStyle.glassAlphaFor(30, true, true), 1e-6);
		// Never thinner than the base; denser below the default transparency and over a sharp game.
		assertTrue(MenuStyle.glassAlphaFor(50, true, false) < MenuStyle.GLASS_DARK - 0.1F, "100 % is plainly thinner than the default");
		// Owner 12-21: 0 is solid with Glass on too, and every step of the track changes the menu.
		assertEquals(1F, MenuStyle.glassAlphaFor(0, true, false), 1e-6);
		assertEquals(1F, MenuStyle.glassAlphaFor(0, false, true), 1e-6);
		for (int p = 5; p <= 50; p += 5) {
			assertTrue(MenuStyle.glassAlphaFor(p, true, false) < MenuStyle.glassAlphaFor(p - 5, true, false), p + "% thinner than " + (p - 5));
		}
		assertEquals(1F, MenuStyle.readableGlassAlpha(1F, 0xFFFFFFFF, 0xFFFFFFFF, 0, 0xFFFFFFFF), 1e-6, "solid stays solid");
		assertTrue(MenuStyle.glassAlphaFor(30, false, false) > MenuStyle.glassAlphaFor(30, true, false));
		assertEquals(0.92F, MenuStyle.readableGlassAlpha(0.5F, 0xFFFFFFFF, 0xFFFFFFFF, 0, 0xFFFFFFFF), 1e-6);
		assertEquals(MenuStyle.GLASS_MIN_BLUR, MenuStyle.glassBlurFor(5));
		assertEquals(10, MenuStyle.glassBlurFor(10));
		assertEquals(0, MenuStyle.glassBlurFor(0));
	}

	@Test
	void layeredLooksLikeTheTwoDrawnInTurn() {
		int top = 0x80FFFFFF;
		int bottom = 0x80000000;
		int one = MenuStyle.layered(top, bottom);
		for (int behind : new int[] {0xFF000000, 0xFF808080, 0xFFFFFFFF}) {
			int twice = Palette.over(top, Palette.over(bottom, behind));
			int once = Palette.over(one, behind);
			for (int shift = 0; shift <= 16; shift += 8) {
				assertTrue(Math.abs(((twice >> shift) & 255) - ((once >> shift) & 255)) <= 2, Integer.toHexString(once) + " vs "
					+ Integer.toHexString(twice));
			}
		}
		assertEquals(0, MenuStyle.layered(0, 0));
	}

	private static String t0(MenuTheme.Look look, int percent) {
		return look.label() + " at " + percent + "%: ";
	}

	private static void need(List<String> failures, String what, int fg, int bg, double bar) {
		double ratio = MenuStyle.contrast(0xFF000000 | fg, 0xFF000000 | bg);
		if (ratio < bar) {
			failures.add(what + String.format(" %.2f < %.1f", ratio, bar));
		}
	}
}

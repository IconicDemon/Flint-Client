package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.MenuTheme;
import com.flintclient.client.render.Palette;
import com.flintclient.client.ui.kit.ds.DsTheme;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Balance (owner 12-21: "Ice Cream goes way too white, barely anything is visible"): in every theme, in game, the cards stand apart
 * from the page, body text reads at 7:1 and secondary text at 4.5:1, the accent reads as a control (3:1) with its words on it at
 * 4.5:1, and a light page is cream, never white. Checked on the kit's tokens (DsTheme: title, Store, rewards, pause panels) and on
 * the Right Shift menu's colours (MenuStyle), solid and as glass over a bright scene (snow).
 */
class ThemeBalanceTest {
	private static final int SNOW = 0xFFF2F4F6;

	@AfterEach
	void back() {
		MenuStyle.glassColorsNow(false);
		MenuStyle.computeColors(MenuTheme.Look.FLINT);
		DsTheme.use("ember");
	}

	private static double c(int a, int b) {
		return DsTheme.contrast(a | 0xFF000000, b | 0xFF000000);
	}

	private static void need(List<String> failures, String what, double value, double min) {
		if (value + 1e-9 < min) {
			failures.add(what + ": " + String.format("%.2f", value) + " < " + min);
		}
	}

	@Test
	void everyKitThemeIsBalanced() {
		List<String> failures = new ArrayList<>();
		for (String id : DsTheme.ids()) {
			DsTheme.use(id);
			int page = DsTheme.BG | 0xFF000000;
			int card = DsTheme.SURFACE_1 | 0xFF000000;
			for (int[] s : new int[][] {{page}, {card}}) {
				String where = s[0] == page ? "page" : "card";
				need(failures, id + " body text on the " + where, c(DsTheme.over(s[0], DsTheme.TEXT), s[0]), 7);
				need(failures, id + " secondary text on the " + where, c(DsTheme.over(s[0], DsTheme.TEXT_2), s[0]), 4.5);
				need(failures, id + " switch on the " + where, c(DsTheme.SWITCH_ON_TRACK, s[0]), 3);
				need(failures, id + " accent mark on the " + where, c(DsTheme.ACCENT_MARK, s[0]), 3);
			}
			need(failures, id + " words on the accent fill", c(DsTheme.ACCENT_INK, DsTheme.ACCENT), 4.5);
			if (DsTheme.light()) {
				need(failures, id + " cards a clear step above the page", c(card, page), 1.1);
				need(failures, id + " strong hairline on the page", c(DsTheme.over(page, DsTheme.LINE_STRONG), page), 1.4);
				need(failures, id + " accent as a control on the card", c(DsTheme.ACCENT, card), 3);
				need(failures, id + " a cream page, not white (luminance under 0.85)", 0.85 - DsTheme.luminance(page), 0);
			}
		}
		assertEquals(List.of(), failures);
	}

	/** OKLCH hue in degrees of an sRGB colour. */
	private static double hue(int argb) {
		double[] v = new double[3];
		for (int i = 0; i < 3; i++) {
			double s = ((argb >> (16 - 8 * i)) & 0xFF) / 255.0;
			v[i] = s <= 0.04045 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
		}
		double l = Math.cbrt(0.4122214708 * v[0] + 0.5363325363 * v[1] + 0.0514459929 * v[2]);
		double m = Math.cbrt(0.2119034982 * v[0] + 0.6806995451 * v[1] + 0.1073969566 * v[2]);
		double s = Math.cbrt(0.0883024619 * v[0] + 0.2817188376 * v[1] + 0.6299787005 * v[2]);
		double a = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s;
		double b = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s;
		return (Math.toDegrees(Math.atan2(b, a)) + 360) % 360;
	}

	@Test
	void presenceDotsKeepTheirFixedHuesOnEveryTheme() {
		List<String> failures = new ArrayList<>();
		java.util.Map<Boolean, int[]> perScheme = new java.util.HashMap<>();
		for (String id : DsTheme.ids()) {
			DsTheme.use(id);
			int[] dots = {DsTheme.STATUS_ONLINE, DsTheme.STATUS_AWAY, DsTheme.STATUS_BUSY};
			String[] names = {"online", "away", "busy"};
			double[][] bands = {{130, 170}, {70, 100}, {15, 40}};
			int[] first = perScheme.putIfAbsent(DsTheme.light(), dots);
			if (first != null && !java.util.Arrays.equals(first, dots)) {
				failures.add(id + ": the presence colours are fixed per scheme, never the theme's own");
			}
			int page = DsTheme.BG | 0xFF000000;
			int card = DsTheme.SURFACE_1 | 0xFF000000;
			for (int i = 0; i < 3; i++) {
				double h = hue(dots[i]);
				if (h < bands[i][0] || h > bands[i][1]) {
					failures.add(id + " " + names[i] + " dot hue " + Math.round(h) + " is outside " + bands[i][0] + "-" + bands[i][1]);
				}
				need(failures, id + " " + names[i] + " dot on the page", c(dots[i], page), 3);
				need(failures, id + " " + names[i] + " dot on the card", c(dots[i], card), 3);
				for (int j = i + 1; j < 3; j++) {
					// Apart in lightness too, so a colour-blind player still tells them apart.
					need(failures, id + " " + names[i] + " and " + names[j] + " dots apart in lightness", c(dots[i], dots[j]), 1.15);
				}
			}
		}
		assertEquals(List.of(), failures);
	}

	@Test
	void everyMenuLookIsBalancedSolidAndAsGlassOverSnow() {
		List<String> failures = new ArrayList<>();
		for (MenuTheme.Look look : MenuTheme.Look.values()) {
			MenuStyle.glassColorsNow(false);
			MenuStyle.computeColors(look);
			int window = MenuStyle.WINDOW | 0xFF000000;
			int block = MenuStyle.BG2 | 0xFF000000;
			need(failures, look + " text on the window", c(MenuStyle.TEXT, window), 7);
			need(failures, look + " text on a block", c(MenuStyle.TEXT, block), 7);
			need(failures, look + " grey text on the window", c(MenuStyle.NEUTRAL, window), 4.5);
			need(failures, look + " on-switch track edge", c(MenuStyle.ACCENT, window), 3);
			if (look.light()) {
				need(failures, look + " blocks a clear step off the window", c(block, window), 1.1);
				need(failures, look + " block ring on the window", c(MenuStyle.RING_LIGHT, window), 1.3);
				need(failures, look + " words on the accent", c(MenuStyle.ON_ACCENT, MenuStyle.ACCENT), 4.5);
				// Glass over snow: the sheet is the cream tint over the bright scene, a card the cream layer and a cocoa edge.
				MenuStyle.glassColorsNow(true);
				MenuStyle.computeColors(look);
				float alpha = MenuStyle.glassAlpha(30, true, look);
				int sheet = Palette.over(Palette.withAlpha(MenuStyle.BG, alpha), SNOW);
				int cardOnGlass = Palette.over(MenuStyle.GLASS_LAYER_TOP, sheet);
				int edge = Palette.over(MenuStyle.GLASS_EDGE, sheet);
				need(failures, look + " glass sheet over snow is not white (luminance under 0.86)", 0.86 - DsTheme.luminance(sheet), 0);
				need(failures, look + " glass card edge over snow", c(edge, sheet), 1.3);
				need(failures, look + " text on a glass card over snow", c(MenuStyle.TEXT, cardOnGlass), 7);
				assertTrue(DsTheme.luminance(cardOnGlass) > DsTheme.luminance(sheet), look + ": the card is the lighter layer");
				MenuStyle.glassColorsNow(false);
			}
		}
		assertEquals(List.of(), failures);
	}
}

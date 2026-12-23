package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.flintclient.client.control.model.MenuTheme;
import com.flintclient.client.render.Palette;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The Right Shift menu has two chip styles (owner-eye #5): the neutral chip and the accent-outline chip. A selected chip and a
 * state tag are the accent-outline chip's own colours (no solid accent block, no green), and each style's words keep 4.5:1 on
 * its fill in every theme.
 */
class ChipStylesTest {
	@AfterEach
	void backToEmber() {
		MenuStyle.useSeeThrough(1, false);
		MenuStyle.computeColors(MenuTheme.Look.FLINT);
	}

	@Test
	void everyChipTokenIsOneOfTheTwoStyles() {
		List<String> failures = new ArrayList<>();
		for (MenuTheme.Look look : MenuTheme.Look.values()) {
			MenuStyle.computeColors(look);
			String t = look.label() + ": ";
			assertEquals(MenuStyle.PILL, MenuStyle.CHIP_SELECTED, t + "a selected chip is the accent chip's tint");
			assertEquals(MenuStyle.PILL, MenuStyle.BADGE, t + "a state tag is the accent chip's tint");
			assertEquals(MenuStyle.CHIP_ACCENT_TEXT, MenuStyle.CHIP_SELECTED_TEXT, t + "selected words");
			assertEquals(MenuStyle.CHIP_ACCENT_TEXT, MenuStyle.BADGE_TEXT, t + "tag words");
			assertEquals(MenuStyle.CHIP_ACCENT_TEXT, MenuStyle.chipInk(1, 0), t + "the painter's accent words");
			need(failures, t + "neutral chip words", MenuStyle.CHIP_TEXT, MenuStyle.CHIP);
			need(failures, t + "accent chip words", MenuStyle.CHIP_ACCENT_TEXT, MenuStyle.PILL);
			need(failures, t + "accent chip words under the pointer", MenuStyle.CHIP_ACCENT_TEXT, MenuStyle.PILL_HOVER);
		}
		assertEquals(List.of(), failures);
	}

	private static void need(List<String> failures, String what, int fg, int bg) {
		double ratio = MenuStyle.contrast(fg | 0xFF000000, Palette.over(bg, MenuStyle.BG | 0xFF000000));
		if (ratio < 4.5) {
			failures.add(what + String.format(" %.2f:1", ratio));
		}
	}
}

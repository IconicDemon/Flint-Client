package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.flintclient.client.control.model.MenuTheme;
import com.flintclient.client.render.Palette;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The Right Shift menu's switches read in every theme, dark and light (WCAG 1.4.11): the edge keeps 3:1 against the window,
 * a block and a tile under the pointer, and each knob 3:1 against its own track. Off never nearly disappears.
 */
class SwitchContrastTest {
	@AfterEach
	void backToEmber() {
		MenuStyle.useSeeThrough(1, false);
		MenuStyle.computeColors(MenuTheme.Look.FLINT);
	}

	@Test
	void switchesKeepThreeToOneInEveryTheme() {
		List<String> failures = new ArrayList<>();
		for (MenuTheme.Look look : MenuTheme.Look.values()) {
			MenuStyle.computeColors(look);
			String t = look.label() + ": ";
			int[] under = {MenuStyle.BG | 0xFF000000, MenuStyle.BG2 | 0xFF000000,
				Palette.lerp(MenuStyle.BG2, MenuStyle.HOVER_LIGHT, 0.35F) | 0xFF000000};
			need(failures, t + "off edge", MenuStyle.SWITCH_OFF_EDGE, under);
			need(failures, t + "on edge", MenuStyle.SWITCH_ON_EDGE, under);
			need(failures, t + "off knob on its track", MenuStyle.SWITCH_OFF_KNOB, MenuStyle.SWITCH_OFF_TRACK);
			need(failures, t + "on knob on its track", MenuStyle.SWITCH_ON_KNOB, MenuStyle.SWITCH_ON_TRACK);
		}
		assertEquals(List.of(), failures);
	}

	private static void need(List<String> failures, String what, int fg, int... against) {
		double worst = MenuStyle.worst(fg | 0xFF000000, against);
		if (worst < 3.0) {
			failures.add(what + String.format(" %.2f:1", worst));
		}
	}
}

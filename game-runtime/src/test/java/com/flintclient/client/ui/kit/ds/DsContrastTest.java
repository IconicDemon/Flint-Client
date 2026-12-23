package com.flintclient.client.ui.kit.ds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The kit's colours read in every theme, dark and Ice Cream alike (WCAG 2): a switch's edge and on track keep 3:1 against
 * every surface a switch sits on and each knob 3:1 against its own track (1.4.11), so an off switch never fades into its
 * card; text keeps 4.5:1 on every surface it is drawn on.
 */
class DsContrastTest {
	@AfterEach
	void backToOrange() {
		DsTheme.use("flint");
	}

	@Test
	void contrastMatchesWcag() {
		assertEquals(21.0, DsTheme.contrast(0xFF000000, 0xFFFFFFFF), 1e-6);
		assertEquals(1.0, DsTheme.contrast(0xFF777777, 0xFF777777), 1e-6);
		// #767676 on white is the classic 4.54:1.
		assertEquals(4.54, DsTheme.contrast(0xFF767676, 0xFFFFFFFF), 0.01);
		int kept = DsTheme.keep(0xFF202020, 0xFFFFFFFF, 3.0, 0xFF101010);
		assertTrue(DsTheme.contrast(kept, 0xFF101010) >= 3.0);
		assertTrue(DsTheme.contrast(kept, 0xFF101010) < 3.6, "moved only as far as needed");
	}

	@Test
	void switchesKeepThreeToOneInEveryTheme() {
		List<String> failures = new ArrayList<>();
		boolean sawLight = false;
		for (String id : DsTheme.ids()) {
			DsTheme.use(id);
			sawLight |= DsTheme.light();
			int[] surfaces = DsTheme.switchSurfaces();
			need(failures, id + ": off switch's edge", DsTheme.SWITCH_OFF_EDGE, 3.0, surfaces);
			need(failures, id + ": off knob on its track", DsTheme.SWITCH_OFF_KNOB, 3.0, DsTheme.SWITCH_OFF_TRACK);
			need(failures, id + ": on track", DsTheme.SWITCH_ON_TRACK, 3.0, surfaces);
			need(failures, id + ": on knob on its track", DsTheme.SWITCH_ON_KNOB, 3.0, DsTheme.SWITCH_ON_TRACK);
			for (int c : new int[] {DsTheme.SWITCH_OFF_TRACK, DsTheme.SWITCH_OFF_EDGE, DsTheme.SWITCH_OFF_KNOB, DsTheme.SWITCH_ON_TRACK,
				DsTheme.SWITCH_ON_KNOB}) {
				assertEquals(0xFF, c >>> 24, id + ": switch colours are opaque");
			}
		}
		assertTrue(sawLight, "a light theme (Ice Cream) is checked");
		assertEquals(List.of(), failures);
	}

	@Test
	void textKeepsFourAndAHalfToOneInEveryTheme() {
		List<String> failures = new ArrayList<>();
		for (String id : DsTheme.ids()) {
			DsTheme.use(id);
			for (int surface : new int[] {DsTheme.BG, DsTheme.SURFACE_1, DsTheme.SURFACE_2, DsTheme.SURFACE_3}) {
				int s = surface | 0xFF000000;
				String on = " on " + Integer.toHexString(s);
				need(failures, id + ": text" + on, DsTheme.over(s, DsTheme.TEXT), 4.5, s);
				need(failures, id + ": secondary text" + on, DsTheme.over(s, DsTheme.TEXT_2), 4.5, s);
				need(failures, id + ": accent text" + on, DsTheme.over(s, DsTheme.ACCENT_TEXT), 4.5, s);
				need(failures, id + ": danger text" + on, DsTheme.over(s, DsTheme.DANGER), 4.5, s);
				need(failures, id + ": warning text" + on, DsTheme.over(s, DsTheme.WARNING), 4.5, s);
			}
			need(failures, id + ": ink on the accent", DsTheme.ACCENT_INK, 4.5, DsTheme.ACCENT | 0xFF000000);
		}
		assertEquals(List.of(), failures);
	}

	static void need(List<String> failures, String what, int fg, double min, int... against) {
		double worst = DsTheme.worstContrast(fg | 0xFF000000, against);
		if (worst < min) {
			failures.add(what + String.format(" %.2f:1 < %.1f:1", worst, min));
		}
	}
}

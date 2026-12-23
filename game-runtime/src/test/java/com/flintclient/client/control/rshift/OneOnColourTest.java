package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.flintclient.client.control.model.MenuTheme;
import com.flintclient.client.ui.kit.ds.DsTheme;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * One "on" colour per theme (owner-eye #4): what is on, enabled, owned, equipped, claimed, online or live is drawn in the
 * theme's accent, never in a second green, in the Right Shift menu ({@code MenuStyle}) and in the 1.0.9 kit ({@code DsTheme}).
 * Mint's accent is itself green, so the check is "within 30° of the accent's hue" (a tint over cream drifts a little), not "not green".
 */
class OneOnColourTest {
	@AfterEach
	void backToEmber() {
		MenuStyle.useSeeThrough(1, false);
		MenuStyle.computeColors(MenuTheme.Look.FLINT);
		DsTheme.use("flint");
	}

	@Test
	void theRightShiftMenusOnColoursAreTheAccent() {
		List<String> failures = new ArrayList<>();
		for (MenuTheme.Look look : MenuTheme.Look.values()) {
			MenuStyle.computeColors(look);
			int accent = MenuStyle.ACCENT;
			String t = look.label() + ": ";
			sameHue(failures, t + "success", MenuStyle.SUCCESS, accent);
			sameHue(failures, t + "success text", MenuStyle.SUCCESS_TEXT, accent);
			sameHue(failures, t + "the Enabled strip", MenuStyle.ENABLED, accent);
			sameHue(failures, t + "the Enabled strip's edge", MenuStyle.ENABLED_EDGE, accent);
			sameHue(failures, t + "the Enabled strip's words", MenuStyle.ENABLED_TEXT, accent);
			sameHue(failures, t + "a state tag", MenuStyle.BADGE, accent);
			sameHue(failures, t + "a state tag's words", MenuStyle.BADGE_TEXT, accent);
			sameHue(failures, t + "an on switch's track", MenuStyle.SWITCH_ON_TRACK, accent);
			sameHue(failures, t + "an on switch's knob", MenuStyle.SWITCH_ON_KNOB, accent);
			need(failures, t + "success text on the window", MenuStyle.SUCCESS_TEXT, MenuStyle.BG, 4.5);
			need(failures, t + "a state tag's words", MenuStyle.BADGE_TEXT, MenuStyle.BADGE, 4.5);
		}
		assertEquals(List.of(), failures);
	}

	@Test
	void theKitsOnColoursAreTheAccent() {
		for (String id : DsTheme.ids()) {
			DsTheme.use(id);
			assertEquals(DsTheme.ACCENT_TEXT, DsTheme.SUCCESS, id + ": success is the accent as words");
			assertEquals(DsTheme.ACCENT_SOFT, DsTheme.SUCCESS_SOFT, id + ": success's fill is the accent's");
		}
	}

	private static void sameHue(List<String> failures, String what, int argb, int accent) {
		double[] a = hueAndChroma(accent);
		double[] c = hueAndChroma(argb);
		if (c[1] < 0.06) {
			// Too grey to have a hue worth naming (a mix toward the text).
			return;
		}
		double d = Math.abs(a[0] - c[0]);
		d = Math.min(d, 360 - d);
		if (d > 30) {
			failures.add(what + String.format(" #%06X is %.0f° off the accent #%06X", argb & 0xFFFFFF, d, accent & 0xFFFFFF));
		}
	}

	/** HSV hue in degrees and chroma (0..1). */
	private static double[] hueAndChroma(int argb) {
		double r = ((argb >> 16) & 0xFF) / 255.0;
		double g = ((argb >> 8) & 0xFF) / 255.0;
		double b = (argb & 0xFF) / 255.0;
		double max = Math.max(r, Math.max(g, b));
		double min = Math.min(r, Math.min(g, b));
		double d = max - min;
		if (d < 1e-9) {
			return new double[] {0, 0};
		}
		double h;
		if (max == r) {
			h = ((g - b) / d) % 6;
		} else if (max == g) {
			h = (b - r) / d + 2;
		} else {
			h = (r - g) / d + 4;
		}
		h *= 60;
		return new double[] {h < 0 ? h + 360 : h, d};
	}

	private static void need(List<String> failures, String what, int fg, int bg, double min) {
		double ratio = MenuStyle.contrast(fg | 0xFF000000, bg | 0xFF000000);
		if (ratio < min) {
			failures.add(what + String.format(" %.2f:1", ratio));
		}
	}
}

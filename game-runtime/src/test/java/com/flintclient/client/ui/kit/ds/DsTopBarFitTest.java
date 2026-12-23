package com.flintclient.client.ui.kit.ds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.render.FontFace;
import com.flintclient.client.render.FontMetrics;
import org.junit.jupiter.api.Test;

/**
 * The top bar's fit ({@link DsTopBar#plan}) with the Right Shift menu's tabs, measured by Poppins' own advances: at 1080p every
 * label at full size with the full padding; at 1280 x 720, a 940-unit window and 854 x 480 (both small windows at the 1.5
 * floor) every label whole, the gap between labels never under 12 px, and the wordmark dropped only when nothing else fits.
 */
class DsTopBarFitTest {
	/** The Right Shift menu's tabs (FlintMenu.TABS). */
	private static final String[] TABS = {"Home", "Mods", "HUD editor", "Settings", "Cosmetics", "Store", "Social"};
	private static final String MEDIUM = "poppins-medium.ttf";
	private static final String SEMIBOLD = "poppins-semibold.ttf";

	/** GUI widths in units: 1080p (2 px a unit), a 940-unit window, 1280 x 720 and 854 x 480 (1.5 px a unit). */
	private static final float W_1080 = 960;
	private static final float W_940 = 940;
	private static final float W_720 = 1280 / 1.5F;
	private static final float W_480 = 854 / 1.5F;

	private static float width(String file, float size, String text) {
		FontMetrics metrics = FontMetrics.of(file);
		assertNotNull(metrics, file);
		float em = 0;
		for (int i = 0; i < text.length(); ) {
			int cp = text.codePointAt(i);
			float a = FontMetrics.advanceEm(metrics, cp);
			em += Float.isNaN(a) ? 0.6F : a;
			i += Character.charCount(cp);
		}
		return em * size;
	}

	/** Each tab's width without padding, as {@code DsTabs.Tab.contentWidth} has it (a unit spare, rounded up). */
	private static float[] tabs(FontFace face) {
		float[] out = new float[TABS.length];
		for (int i = 0; i < TABS.length; i++) {
			out[i] = (float) Math.ceil(width(MEDIUM, face.size(), TABS[i]) + 1);
		}
		return out;
	}

	/**
	 * The room between the bar's side padding and its right group as the Right Shift menu fills it: the Merit chip with a five-digit
	 * balance, the account (a 16-letter name, capped at 64 units in a bar under 700, as FlintMenu.Account does) and the close button.
	 */
	private static float room(float barW) {
		float merit = Ds.S12 + 11.5F + Ds.S8 + width(SEMIBOLD, DsType.STRONG.size(), "12,345") + Ds.S12;
		float name = width(MEDIUM, DsType.LABEL.size(), "Notch_The_Second");
		if (barW < 700) {
			name = Math.min(name, 64);
		}
		float account = Ds.ICON_LG + Ds.S8 + name + Ds.S16;
		// The right group, then the close button (32 px) 16 px after it.
		float group = merit + Ds.S8 + account + Ds.S16 + 16;
		return barW - 2 * DsTopBar.SIDE - group - Ds.S32;
	}

	private static float wordmarkSpace() {
		return Ds.ICON_20 + Ds.S8 + width(SEMIBOLD, DsType.TITLE.size(), "Flint") + Ds.S32;
	}

	private static float markSpace() {
		return Ds.ICON_20 + Ds.S32;
	}

	private static DsTopBar.Plan plan(float barW) {
		return DsTopBar.plan(room(barW), wordmarkSpace(), markSpace(), tabs(DsType.LABEL), tabs(DsTabs.TOPBAR_SMALL));
	}

	/** The plan's labels, padding and left end take no more than the room: no label is cut. */
	private static void assertWhole(float barW) {
		DsTopBar.Plan p = plan(barW);
		float[] widths = p.small() ? tabs(DsTabs.TOPBAR_SMALL) : tabs(DsType.LABEL);
		float total = (p.wordmark() ? wordmarkSpace() : markSpace()) + 2 * p.pad() * widths.length;
		for (float w : widths) {
			total += w;
		}
		assertTrue(total <= room(barW) + 0.01F, "at " + barW + " units: " + total + " of " + room(barW) + " (" + p + ")");
		assertTrue(p.pad() >= DsTopBar.MIN_PAD, "at " + barW + " units the gap is under 12 px: " + p);
	}

	@Test
	void at1080pEveryTabIsFullSize() {
		DsTopBar.Plan p = plan(W_1080);
		assertFalse(p.small(), p.toString());
		assertTrue(p.wordmark(), p.toString());
		assertEquals(Ds.S16, p.pad(), 0.001F);
		assertWhole(W_1080);
	}

	@Test
	void at1280x720EveryTabIsWholeWithTheWordmark() {
		assertWhole(W_720);
		assertTrue(plan(W_720).wordmark(), plan(W_720).toString());
	}

	@Test
	void atA940UnitWindowEveryTabIsWhole() {
		assertWhole(W_940);
		assertTrue(plan(W_940).wordmark(), plan(W_940).toString());
	}

	@Test
	void at854x480EveryTabIsWhole() {
		assertWhole(W_480);
	}

	@Test
	void theStepsGoInOrder() {
		float[] full = {100, 100};
		float[] small = {90, 90};
		// Room for the full padding: 16 px each side.
		assertEquals(new DsTopBar.Plan(Ds.S16, false, true), DsTopBar.plan(50 + 200 + 4 * Ds.S16 + 10, 50, 20, full, small));
		// Less: the padding shrinks first, the face stays.
		DsTopBar.Plan shrunk = DsTopBar.plan(50 + 200 + 4 * 5, 50, 20, full, small);
		assertFalse(shrunk.small());
		assertEquals(5, shrunk.pad(), 0.001F);
		// Under the 12 px gap with the full face: the small face.
		DsTopBar.Plan smaller = DsTopBar.plan(50 + 200 + 4 * 2, 50, 20, full, small);
		assertTrue(smaller.small() && smaller.wordmark());
		assertTrue(smaller.pad() >= DsTopBar.MIN_PAD);
		// Under it with the small face too: the wordmark's text goes, the mark stays.
		DsTopBar.Plan markOnly = DsTopBar.plan(50 + 180 + 4 * 2, 50, 20, full, small);
		assertTrue(markOnly.small());
		assertFalse(markOnly.wordmark());
	}
}

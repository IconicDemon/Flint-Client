package com.flintclient.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * The Merit is drawn pixel-exact at whole multiples of its art (rounded down, at least 1×) at 720p and up; only a small GUI
 * (under 1.25 px a unit) draws it under 1×, from the hand-pixelled 15 and 11 px stars; always in its own colours.
 */
class MeritSnapTest {
	@Test
	void theStarSnapsDownToWholeMultiplesOf23() {
		assertEquals(23, MeritIcon.crispSize(23));
		assertEquals(23, MeritIcon.crispSize(45), "45 px is under 2×: drawn at 1×, never resampled to 45");
		assertEquals(46, MeritIcon.crispSize(46));
		assertEquals(46, MeritIcon.crispSize(68));
		assertEquals(69, MeritIcon.crispSize(69));
		assertEquals(368, MeritIcon.crispSize(380));
	}

	@Test
	void at720pAndUpUnderOneTimesIsStillOneTimes() {
		for (float scale : new float[] {1.25F, 1.5F, 2.0F, 2.5F, 4.0F}) {
			assertEquals(23, MeritIcon.crispSize(1, scale));
			assertEquals(23, MeritIcon.crispSize(16, scale), "the top bar at 1080p keeps the crisp 23 px star");
			assertEquals(23, MeritIcon.crispSize(12, scale), "and at 720p");
			assertEquals(23, MeritIcon.crispStar(16, scale));
			assertEquals(23, MeritIcon.crispStar(12, scale));
		}
	}

	@Test
	void aSmallGuiTakesTheLargestHandPixelledStarThatFits() {
		assertEquals(15, MeritIcon.crispSize(16, 1.0F), "854 x 480: the 15 px star beside 10-unit text");
		assertEquals(15, MeritIcon.crispSize(22, 1.0F));
		assertEquals(11, MeritIcon.crispSize(14, 1.0F));
		assertEquals(11, MeritIcon.crispSize(11, 1.0F));
		assertEquals(9, MeritIcon.crispSize(9, 1.0F), "the hand-pixelled 9 px star");
		assertEquals(9, MeritIcon.crispSize(10, 1.0F));
		assertEquals(7, MeritIcon.crispSize(7, 1.0F), "the hand-pixelled 7 px star");
		assertEquals(7, MeritIcon.crispSize(8, 1.0F));
		assertEquals(7, MeritIcon.crispSize(5, 1.0F), "never under the 7 px star: never an averaged smudge");
		assertEquals(23, MeritIcon.crispSize(23, 1.0F), "1× and up: the art itself");
		assertEquals(15, MeritIcon.crispStar(16, 1.0F));
		assertEquals(23, MeritIcon.crispStar(21, 1.0F), "just under 1×: aim at 1×");
	}

	@Test
	void theShrunkStarKeepsItsColoursAndFillsItsSize() {
		int[] art = new int[23 * 23];
		java.util.Arrays.fill(art, 0xFFE0A030);
		Pixels small = MeritIcon.shrink(new Pixels(23, 23, art), 9);
		assertEquals(9, small.width());
		for (int p : small.argb()) {
			assertEquals(0xFFE0A030, p);
		}
		int[] half = new int[23 * 23];
		for (int i = 0; i < half.length; i++) {
			half[i] = i % 23 < 11 ? 0xFF102030 : 0;
		}
		Pixels edge = MeritIcon.shrink(new Pixels(23, 23, half), 8);
		assertEquals(0x102030, edge.argb()[3] & 0xFFFFFF, "a pixel half over the edge keeps the colour, only its alpha drops");
	}

	@Test
	void everySizeTheStoreAsksForAt854IsAHandPixelledStar() {
		// 854 x 480 (about 0.89 px a unit): the top-bar chip (Ds.ICON_SM, 8 units), the cards (11.5), the compact hero (18), the
		// item page and full hero (23) and the Rewards pills, each to a star drawn from its own pixels.
		for (float scale : new float[] {0.75F, 0.89F, 1.0F, 1.2F}) {
			for (float units : new float[] {8, 11.5F, 18, 23}) {
				int px = Math.max(1, Math.round(units * scale));
				int s = MeritIcon.crispSize(px, scale);
				boolean hand = s == MeritIcon.STAR_PIXELS;
				for (int v : MeritIcon.SMALL_STARS) {
					hand |= s == v;
				}
				assertEquals(true, hand, units + " units at " + scale + " px a unit drew a " + s + " px star (not a hand size)");
			}
		}
		for (int px = 1; px < MeritIcon.STAR_PIXELS; px++) {
			int s = MeritIcon.crispSize(px, 0.89F);
			assertEquals(true, s == 7 || s == 9 || s == 11 || s == 15, px + " px asked drew " + s);
		}
	}

	@Test
	void theClusterSnapsToItsOwn31() {
		assertEquals(31, MeritIcon.snap(40, MeritIcon.CLUSTER_PIXELS));
		assertEquals(62, MeritIcon.snap(62, MeritIcon.CLUSTER_PIXELS));
		assertEquals(62, MeritIcon.snap(92, MeritIcon.CLUSTER_PIXELS));
		assertEquals(31, MeritIcon.snap(5, MeritIcon.CLUSTER_PIXELS));
	}

	@Test
	void aLayoutsAimedSizeIsDrawnAsIs() {
		for (float scale : new float[] {1.0F, 1.5F, 2.0F}) {
			for (int px = 1; px < 400; px++) {
				int aimed = MeritIcon.crispStar(px, scale);
				assertEquals(aimed, MeritIcon.crispSize(aimed, scale), "crispStar's size is one draw keeps");
			}
		}
	}

	@Test
	void theHandPixelledStarsShipBesideTheArt() {
		for (int size : MeritIcon.SMALL_STARS) {
			assertEquals(true, MeritIcon.class.getResource("/assets/flintclient/textures/gui/merit_" + size + ".png") != null
					|| new java.io.File("src/client/resources/assets/flintclient/textures/gui/merit_" + size + ".png").isFile(), "merit_" + size);
		}
	}

	@Test
	void aColourPassedInKeepsOnlyItsOpacity() {
		assertEquals(0xFFFFFFFF, MeritIcon.opacityOnly(0xFFE37C8E), "no tint: the art's own colours");
		assertEquals(0x66FFFFFF, MeritIcon.opacityOnly(0x66FFFFFF), "a claimed day: plain 40% opacity");
		assertEquals(0x80FFFFFF, MeritIcon.opacityOnly(0x80123456));
	}

	@Test
	void aStarBesideTextDoublesFrom2560Up() {
		assertEquals(23, MeritIcon.textStar(1.5F), "720p and 854x480");
		assertEquals(23, MeritIcon.textStar(2.0F), "1080p");
		assertEquals(46, MeritIcon.textStar(2.5F), "2560x1440");
		assertEquals(46, MeritIcon.textStar(4.0F), "3840x2160: never smaller than the digits");
		for (float s = 1.0F; s <= 6.0F; s += 0.25F) {
			assertEquals(0, MeritIcon.textStar(s) % MeritIcon.STAR_PIXELS, "whole multiples only");
		}
	}
}

package com.flintclient.client.ui.screen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The menu switch's one move (lead 12-22, round 5): one timeline both ways, leaving words first, arriving words last, no scale. */
class MenuSwitchCurveTest {
	private static final int STEPS = 3000;
	private static final float MILLIS = 300.0F;

	@Test
	void theLeavingWordsGoInTheFirst120Ms() {
		assertEquals(1.0F, MenuSwitchCurve.leaving(0.0F), 1e-6F);
		assertEquals(0.0F, MenuSwitchCurve.leaving(120.0F / MILLIS), 1e-6F);
		assertEquals(0.0F, MenuSwitchCurve.leaving(1.0F), 1e-6F);
		assertTrue(MenuSwitchCurve.leaving(0.01F) < 1.0F, "they start going on the first frame");
	}

	@Test
	void theArrivingWordsComeInFromAbout150MsToTheEnd() {
		float start = MenuSwitchCurve.IN_START * MILLIS;
		assertTrue(start >= 120.0F && start <= 160.0F, "arriving words start at " + start + " ms");
		assertEquals(0.0F, MenuSwitchCurve.arriving(MenuSwitchCurve.IN_START), 1e-6F);
		assertEquals(1.0F, MenuSwitchCurve.arriving(1.0F), 1e-6F);
	}

	@Test
	void theBackgroundsCrossOverTheWholeMove() {
		assertEquals(0.0F, MenuSwitchCurve.scene(0.0F), 1e-6F);
		assertEquals(0.5F, MenuSwitchCurve.scene(0.5F), 1e-6F);
		assertEquals(1.0F, MenuSwitchCurve.scene(1.0F), 1e-6F);
		assertTrue(MenuSwitchCurve.scene(0.05F) > 0.0F, "the background moves from the first frames");
		// Review 12-22 (360 background): coming back, the background must not be all Flint's at about 160 ms while the words are
		// still coming in.
		assertTrue(MenuSwitchCurve.scene(160.0F / MILLIS) < 0.6F, "the background at 160 ms: " + MenuSwitchCurve.scene(160.0F / MILLIS));
		assertTrue(MenuSwitchCurve.scene(250.0F / MILLIS) < 0.95F, "the background still crossing at 250 ms");
	}

	@Test
	void theTwoMenusWordsNeverBothShow() {
		for (int i = 0; i <= STEPS; i++) {
			float t = i / (float) STEPS;
			float both = Math.min(MenuSwitchCurve.leaving(t), MenuSwitchCurve.arriving(t));
			assertEquals(0.0F, both, 1e-6F, "both menus' words at t=" + t);
		}
		assertTrue(MenuSwitchCurve.OUT_END < MenuSwitchCurve.IN_START, "the leaving words are gone before the arriving ones start");
	}

	@Test
	void theLeavingWordsAreSeenForMoreThanOneTickAndTheBeatBetweenIsShort() {
		// As drawn (MenuSwitchCurve.words: nothing below the text cut), the leaving words show for more than a game tick (about
		// 50-70 ms; review 12-22: they used to blink out inside one), and the beat with no words at all (the backgrounds keep
		// crossing through it) stays near the 60 ms of a fade-through.
		float lastOut = 0.0F;
		float firstIn = 1.0F;
		for (int i = 0; i <= STEPS; i++) {
			float t = i / (float) STEPS;
			if (MenuSwitchCurve.words(MenuSwitchCurve.leaving(t)) > 0.0F) {
				lastOut = t;
			}
			if (MenuSwitchCurve.words(MenuSwitchCurve.arriving(t)) > 0.0F && t < firstIn) {
				firstIn = t;
			}
		}
		assertTrue(lastOut * MILLIS >= 75.0F, "leaving words seen until " + lastOut * MILLIS + " ms");
		assertTrue((firstIn - lastOut) * MILLIS <= 70.0F, "beat with no words " + (firstIn - lastOut) * MILLIS + " ms");
		assertTrue(MenuSwitchCurve.scene(lastOut) > 0.1F && MenuSwitchCurve.scene(firstIn) < 0.6F, "the backgrounds are mid-cross through the beat");
	}

	@Test
	void wordsBelowTheTextCutAreNotDrawnAtAll() {
		// Minecraft's text shader drops text fainter than a tenth: the layer's icons go with it, never after it.
		assertEquals(0.0F, MenuSwitchCurve.words(0.0F), 0.0F);
		assertEquals(0.0F, MenuSwitchCurve.words(MenuSwitchCurve.TEXT_CUT - 0.001F), 0.0F);
		assertEquals(MenuSwitchCurve.TEXT_CUT, MenuSwitchCurve.words(MenuSwitchCurve.TEXT_CUT), 0.0F);
		assertEquals(0.5F, MenuSwitchCurve.words(0.5F), 0.0F);
		assertEquals(1.0F, MenuSwitchCurve.words(1.0F), 0.0F);
		// 4/255 and below (where Minecraft 1.21.1's and 1.8.9's fonts turn faint text opaque) is well under the cut.
		assertTrue(4.0F / 255.0F < MenuSwitchCurve.TEXT_CUT);
	}

	@Test
	void eachPartOnlyMovesOneWay() {
		float out = 1.0F;
		float in = 0.0F;
		float scene = 0.0F;
		for (int i = 1; i <= STEPS; i++) {
			float t = i / (float) STEPS;
			assertTrue(MenuSwitchCurve.leaving(t) <= out + 1e-6F, "the leaving words only fade");
			assertTrue(MenuSwitchCurve.arriving(t) >= in - 1e-6F, "the arriving words only come in");
			assertTrue(MenuSwitchCurve.scene(t) >= scene - 1e-6F, "the backgrounds cross one way");
			out = MenuSwitchCurve.leaving(t);
			in = MenuSwitchCurve.arriving(t);
			scene = MenuSwitchCurve.scene(t);
		}
	}

	@Test
	void theWordsEaseOutBothWays() {
		assertEasesOut("arriving words", MenuSwitchCurve.IN_START, 1.0F, MenuSwitchCurve::arriving);
		assertEasesOut("leaving words (as gone)", 0.0F, MenuSwitchCurve.OUT_END, t -> 1.0F - MenuSwitchCurve.leaving(t));
	}

	@Test
	void theBackgroundCrossfadeIsSymmetric() {
		// The same curve serves both directions; its second half mirrors its first, so neither way lands late.
		for (int i = 0; i <= 100; i++) {
			float t = i / 100.0F;
			assertEquals(1.0F - MenuSwitchCurve.scene(t), MenuSwitchCurve.scene(1.0F - t), 1e-5F);
		}
	}

	private interface Curve {
		float at(float t);
	}

	private static void assertEasesOut(String what, float from, float to, Curve curve) {
		float last = curve.at(from);
		float lastStep = Float.MAX_VALUE;
		int n = 200;
		for (int i = 1; i <= n; i++) {
			float now = curve.at(from + (to - from) * i / n);
			float step = now - last;
			assertTrue(step <= lastStep + 1e-5F, what + " speeds up at step " + i);
			lastStep = step;
			last = now;
		}
		assertTrue(curve.at(from + (to - from) / 2.0F) >= 0.75F, what + " does most of its run in the first half");
	}
}

package com.flintclient.client.ui.kit.ds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.ui.Motion;
import org.junit.jupiter.api.Test;

/**
 * The Right Shift menu's motion spec (owner 12-21: "too instantly … doesn't have those smoothness"): instant response, short
 * premium motion. Pure timing only; the frames are proven in game.
 */
class DsPageMotionTest {
	@Test
	void theTimingsAreTheSpec() {
		assertTrue(DsMotion.PAGE_IN >= 140 && DsMotion.PAGE_IN <= 180, "page in 140-180 ms");
		assertTrue(DsMotion.PAGE_OUT <= 100, "the old page gone within ~90 ms");
		assertTrue(DsMotion.PAGE_SLIDE >= 4 && DsMotion.PAGE_SLIDE <= 8, "a short slide");
		assertTrue(DsMotion.RISE >= 4 && DsMotion.RISE <= 8, "a small rise");
		assertEquals(0, DsPages.IN_DELAY, "the new page never waits for the old one");
		assertTrue(DsMotion.MARK >= 100 && DsMotion.MARK <= 160, "the tab mark and nav highlight glide 100-160 ms");
		assertTrue(DsMotion.markMillis(1) <= DsMotion.PAGE_IN, "a one-step glide arrives no later than the page body");
		assertTrue(DsMotion.markMillis(100) <= 180, "no glide past 180 ms, however far");
		assertEquals(120, DsMotion.KNOB, "a switch knob slides 120 ms");
		assertTrue(DsMotion.ITEM_STAGGER <= 12, "tiles at most 12 ms apart");
		int homeOpening = (DsMotion.CARD_STAGGER_MAX - 1) * DsMotion.CARD_STAGGER + DsMotion.CARD_OPEN;
		assertTrue(homeOpening <= 200, "Home's whole opening within 200 ms: " + homeOpening);
	}

	@Test
	void thePressFrameShowsTheChangeAndNoFrameShowsBothPages() {
		// Frame 0 (review 12-22, rounds 2 and 3): a fade-through. The old page is gone (never two pages of text over each other),
		// the new one already 62 % in (the click shows at once, and hopping tabs never dips the content to a dim blink).
		assertEquals(DsMotion.PAGE_OUT_FROM, DsMotion.pageOutAlpha(0), 1e-6F);
		assertEquals(DsMotion.PAGE_IN_FROM, DsMotion.pageInAlpha(0), 1e-6F);
		assertTrue(DsMotion.pageOutAlpha(0) <= 0.1F, "the outgoing page is at most 10 % on the press frame: " + DsMotion.pageOutAlpha(0));
		assertTrue(!DsMotion.pageOutDrawn(), "the page left is not drawn at all");
		assertTrue(DsMotion.pageInAlpha(0) >= 0.6F && DsMotion.pageInAlpha(0) <= 0.65F, "the new page starts 60-65 % in: " + DsMotion.pageInAlpha(0));
		assertEquals(165, DsMotion.PAGE_IN, "and comes the rest of the way over 165 ms");
		assertEquals(8, DsMotion.PAGE_SLIDE, 1e-6F, "sliding 8 units");
		// 40 ms: the old page's text is gone (under 3 %), the new one well in.
		assertTrue(DsMotion.pageOutAlpha(40) < 0.03F, "old page gone by 40 ms: " + DsMotion.pageOutAlpha(40));
		assertTrue(DsMotion.pageInAlpha(40) > 0.75F, "new page well in by 40 ms: " + DsMotion.pageInAlpha(40));
		assertEquals(0, DsMotion.pageOutAlpha(DsMotion.PAGE_OUT), 1e-6F);
		assertEquals(1, DsMotion.pageInAlpha(DsMotion.PAGE_IN), 1e-6F);
		assertTrue(DsMotion.PAGE_OUT <= 60, "the old page gone by about 55 ms");
		// A switch: its knob a third across (and its track a third coloured) on the click frame, not at rest.
		float knob = DsMotion.easeOutCubic(DsMotion.KNOB_LEAD / (float) DsMotion.KNOB);
		assertTrue(knob >= 0.25F && knob <= 0.45F, "knob on the click frame: " + knob);
		// A menu opening shows on its first frame; a close drops at once and is gone within ~90 ms.
		assertTrue(DsMotion.CLOSE_FROM <= 0.65F && DsMotion.CLOSE_FAST <= 90, "close: down at once, gone within 90 ms");
		assertTrue(DsMotion.easeOut(DsScreen.OPEN_LEAD / (float) DsMotion.OPEN_CONTENT) >= 0.25F, "open: about a third in on frame 0");
	}

	@Test
	void theMarkGlidesByDistanceInsteadOfTeleporting() {
		// Review 12-22, round 3: the nav highlight and the tab line were two thirds there on the click frame and done by 40 ms.
		// Now 120 ms for one row or tab, 20 ms more a step, 180 ms from four on, ease-out cubic.
		assertEquals(120, DsMotion.markMillis(1));
		assertEquals(120, DsMotion.markMillis(0.4F), "a part step glides as one");
		assertEquals(140, DsMotion.markMillis(2));
		assertEquals(160, DsMotion.markMillis(-3), "either way");
		assertEquals(180, DsMotion.markMillis(4));
		assertEquals(180, DsMotion.markMillis(9));
		for (int steps = 1; steps <= 6; steps++) {
			int millis = DsMotion.markMillis(steps);
			float press = DsMotion.markAt(0, millis);
			// About one frame's lead: the click shows on its frame (the label lights at once), the mark a fifth of the way.
			assertTrue(press >= 0.15F && press <= 0.25F, steps + " steps, press frame: " + press);
			float at40 = DsMotion.markAt(40, millis);
			assertTrue(at40 < 0.85F, steps + " steps: still travelling at 40 ms: " + at40);
			assertTrue(DsMotion.markAt(80, millis) > 0.85F, steps + " steps: nearly there by 80 ms");
			assertEquals(1, DsMotion.markAt(millis, millis), 1e-6F, "there at its end");
			float last = press;
			for (int ms = 1; ms <= millis; ms++) {
				float v = DsMotion.markAt(ms, millis);
				assertTrue(v >= last && v <= 1, "never back, never past (no bounce)");
				last = v;
			}
		}
	}

	@Test
	void easeOutCubicStartsAtOnceAndSettlesWithoutOvershoot() {
		assertEquals(0, DsMotion.easeOutCubic(0), 1e-6F);
		assertEquals(1, DsMotion.easeOutCubic(1), 1e-6F);
		assertEquals(1 - 0.75F * 0.75F * 0.75F, DsMotion.easeOutCubic(0.25F), 1e-6F);
		// The first frame after the click already shows movement (60 FPS: 16.7 ms of 170).
		assertTrue(DsMotion.easeOutCubic(16.7F / DsMotion.PAGE_IN) > 0.25F, "visible on the very next frame");
		float last = 0;
		for (int i = 1; i <= 100; i++) {
			float v = DsMotion.easeOutCubic(i / 100F);
			assertTrue(v >= last && v <= 1, "monotonic, never past 1 (no bounce)");
			last = v;
		}
		assertEquals(1, DsMotion.easeOutCubic(2), 1e-6F, "clamped");
	}

	@Test
	void theIncomingPageSlidesFromTheSideTheTabsMoved() {
		float[] out = new float[2];
		DsMotion.pageShift(0, 1, false, out);
		assertEquals(DsMotion.PAGE_SLIDE, out[0], 1e-6F, "a later tab: in from the right");
		assertEquals(0, out[1], 1e-6F);
		DsMotion.pageShift(0, -1, false, out);
		assertEquals(-DsMotion.PAGE_SLIDE, out[0], 1e-6F, "an earlier tab: in from the left");
		DsMotion.pageShift(0, 0, false, out);
		assertEquals(0, out[0], 1e-6F);
		assertEquals(DsMotion.RISE, out[1], 1e-6F, "same tab: it rises");
		DsMotion.pageShift(1, 1, false, out);
		assertEquals(0, out[0], 1e-6F, "there at the end");
		DsMotion.pageShift(0, 1, true, out);
		assertEquals(0, out[0], 1e-6F, "menu animations off: nothing moves");
		assertEquals(0, out[1], 1e-6F);
	}

	@Test
	void hoverComesInFasterThanItGoes() {
		// Three time constants (95 % of the way): in about 90 ms, out about 140 ms; a press darkens in about 60 ms.
		assertEquals(90, 3000 * Motion.HOVER_IN, 5);
		assertEquals(140, 3000 * Motion.HOVER_OUT, 5);
		assertEquals(60, 3000 * Motion.PRESS_IN, 5);
		assertEquals(Motion.HOVER_IN, Motion.tau(0, 1, Motion.HOVER_IN, Motion.HOVER_OUT), 0);
		assertEquals(Motion.HOVER_OUT, Motion.tau(1, 0, Motion.HOVER_IN, Motion.HOVER_OUT), 0);
		// The frame the pointer arrives shows about half the tint (review 12-22, round 3: 0.3 was too faint to read).
		assertTrue(Motion.HOVER_LEAD >= 0.4F && Motion.HOVER_LEAD <= 0.5F, "hover lead: " + Motion.HOVER_LEAD);
	}

	@Test
	void anOpeningShowsAboutAThirdOnItsFirstFrame() {
		// Review 12-22, round 3: the screen (and the dim behind it) a third in on frame 0, and Home's cards with it (they fade
		// only with the screen now, so no card is under 30 %).
		float first = DsMotion.easeOut(DsScreen.OPEN_LEAD / (float) DsMotion.OPEN_CONTENT);
		assertTrue(first >= 0.3F && first <= 0.4F, "open, frame 0: " + first);
	}
}

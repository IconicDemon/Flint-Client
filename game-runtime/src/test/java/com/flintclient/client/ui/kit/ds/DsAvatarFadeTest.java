package com.flintclient.client.ui.kit.ds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.render.Canvas;
import org.junit.jupiter.api.Test;

/**
 * A skin face goes straight to the frame, past the canvas, so it takes the canvas's opacity and a scroll view's edge fade as a
 * tint (review r2, P1-1: a head sat solid at the list's clip, a dash under "Snow Fort").
 */
class DsAvatarFadeTest {
	@Test
	void aFaceAtFullStrengthIsDrawnAsItIs() {
		assertEquals(-1, DsAvatar.faceTint(1.0F), "untinted: the face's own colours");
		assertEquals(-1, DsAvatar.faceTint(1.5F), "never brighter than itself");
	}

	@Test
	void aFaceAtTheVeryEdgeIsNotDrawn() {
		assertEquals(0, DsAvatar.faceTint(0.0F));
		assertEquals(0, DsAvatar.faceTint(0.01F), "a few percent would show as a hard sliver at the clip");
	}

	@Test
	void aFadingFaceIsWhiteAtItsStrength() {
		int half = DsAvatar.faceTint(0.5F);
		assertEquals(0xFFFFFF, half & 0xFFFFFF, "white: the skin keeps its colours");
		assertEquals(128, half >>> 24);
		int last = 255;
		for (int i = 20; i >= 1; i--) {
			int tint = DsAvatar.faceTint(i / 20.0F);
			int a = tint == -1 ? 255 : tint >>> 24;
			assertTrue(a <= last, "less of the face as the fade deepens");
			last = a;
		}
	}

	@Test
	void theFadeAFaceTakesIsTheBandsEasedStrength() {
		// The middle of a face in the outer half of a full-strength band: the tint is the band's own alpha there.
		float a = Canvas.edgeAlpha(0.25F, 1.0F);
		int tint = DsAvatar.faceTint(a);
		assertEquals(Math.round(a * 255.0F), tint >>> 24);
	}
}

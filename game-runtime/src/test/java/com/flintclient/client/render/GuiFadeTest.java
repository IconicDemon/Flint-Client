package com.flintclient.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The game's pictures fading with their Flint layer (review 12-22): the alpha each picture's quad takes. */
class GuiFadeTest {
	@AfterEach
	void clear() {
		GuiFade.pending(1);
		GuiFade.reset();
	}

	@Test
	void aPictureSubmittedOnAFadingLayerTakesItsAlphaPremultiplied() {
		Object item = new Object();
		Object other = new Object();
		GuiFade.pending(0.5F);
		GuiFade.submitted(item);
		GuiFade.pending(1);
		GuiFade.submitted(other);
		assertEquals(0x80808080, GuiFade.color(item, -1), "white at half alpha, every channel times the alpha");
		assertEquals(-1, GuiFade.color(other, -1), "a picture on a layer all there stays as the game draws it");
		GuiFade.reset();
		assertEquals(-1, GuiFade.color(item, -1), "nothing is kept past its frame");
	}

	@Test
	void premultipliedWhite() {
		assertEquals(0, GuiFade.premultiplied(0));
		assertEquals(-1, GuiFade.premultiplied(1));
		assertEquals(-1, GuiFade.premultiplied(2), "clamped");
	}

	@Test
	void picturesFadeFromTheFirstFrameOnceAllThreeHooksAreIn() {
		// Review 12-22, round 3: waiting for the first item quad made the Home card's player pop in on the first open.
		try {
			assertFalse(GuiFade.fades(), "no hooks: a picture waits for its layer");
			GuiFade.hooked("GuiFadeStateMixin", true);
			GuiFade.hooked("GuiFadeRendererMixin", true);
			assertFalse(GuiFade.fades(), "two of three: still waiting");
			GuiFade.hooked("GuiFadePictureMixin", true);
			assertTrue(GuiFade.fades(), "all three in: fading from the first frame, before any item went through");
			GuiFade.hooked("GuiFadeRendererMixin", false);
			assertFalse(GuiFade.fades(), "an injection that found no target turns it back off");
		} finally {
			GuiFade.hooked("GuiFadeStateMixin", false);
			GuiFade.hooked("GuiFadeRendererMixin", false);
			GuiFade.hooked("GuiFadePictureMixin", false);
		}
	}
}

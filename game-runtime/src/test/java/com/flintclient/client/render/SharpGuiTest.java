package com.flintclient.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SharpGuiTest {
	@Test
	void halfStepsDrawAtTheNextWholeScale() {
		assertEquals(3, SharpGui.drawScale(2.5));
		assertEquals(2, SharpGui.drawScale(1.5));
		assertEquals(4, SharpGui.drawScale(3.5));
		assertEquals(1, SharpGui.drawScale(0.5));
	}

	@Test
	void wholeScalesAndNoScaleHaveNoPass() {
		assertEquals(0, SharpGui.drawScale(0));
		assertEquals(0, SharpGui.drawScale(1));
		assertEquals(0, SharpGui.drawScale(2));
		assertEquals(0, SharpGui.drawScale(3.0));
		assertEquals(0, SharpGui.drawScale(-1));
		assertEquals(0, SharpGui.drawScale(Double.NaN));
	}

	@Test
	void theTargetIsLargerThanTheWindowNeverSmaller() {
		// 2.5 on 1920x1080: 768x432 GUI units, drawn at 3 into 2304x1296, shrunk 1.2x.
		int w = (int) Math.ceil(1920 / 2.5);
		int h = (int) Math.ceil(1080 / 2.5);
		assertEquals(2304, SharpGui.targetSize(w, SharpGui.drawScale(2.5)));
		assertEquals(1296, SharpGui.targetSize(h, SharpGui.drawScale(2.5)));
		assertEquals(1.2F, SharpGui.footprint(2304, 1920), 1e-6F);
		// 1.5 on 2560x1440: 1707 units (one over: the window's ceil), drawn at 2.
		int w15 = (int) Math.ceil(2560 / 1.5);
		assertTrue(SharpGui.footprint(SharpGui.targetSize(w15, 2), 2560) > 1F);
	}

	@Test
	void everyPixelWeighsExactlyItsFootprint() {
		float scale = 1.2F;
		for (int pixel = 0; pixel < 50; pixel++) {
			float total = 0;
			for (int texel = 0; texel < 80; texel++) {
				total += SharpGui.weight(pixel, texel, scale);
			}
			assertEquals(scale, total, 1e-4F);
		}
	}

	@Test
	void aGuiTexelCoversTheSameAreaEverywhere() {
		// At 2.5 one GUI texel is 3 target texels; whatever its phase, it adds up to 2.5 window pixels in total.
		float scale = 1.2F;
		for (int guiTexel = 0; guiTexel < 40; guiTexel++) {
			float covered = 0;
			for (int pixel = 0; pixel < 200; pixel++) {
				for (int t = guiTexel * 3; t < guiTexel * 3 + 3; t++) {
					covered += SharpGui.weight(pixel, t, scale) / scale;
				}
			}
			assertEquals(2.5F, covered, 1e-3F);
		}
	}

	@Test
	void onlyScreenBlendingPipelinesDrawOnTheWindow() {
		assertTrue(SharpGui.drawsAgainstScreen("minecraft:pipeline/crosshair"));
		assertTrue(SharpGui.drawsAgainstScreen("minecraft:pipeline/gui_invert"));
		assertTrue(SharpGui.drawsAgainstScreen("minecraft:pipeline/gui_text_highlight"));
		assertTrue(SharpGui.drawsAgainstScreen("minecraft:pipeline/vignette"));
		assertTrue(SharpGui.drawsAgainstScreen("minecraft:pipeline/gui_nausea_overlay"));
		assertFalse(SharpGui.drawsAgainstScreen("minecraft:pipeline/gui_textured"));
		assertFalse(SharpGui.drawsAgainstScreen("minecraft:pipeline/gui"));
		assertFalse(SharpGui.drawsAgainstScreen(null));
	}
}

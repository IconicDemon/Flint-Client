package com.flintclient.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * A HUD box drawn as one pre-rasterised rounded rectangle (Canvas.roundRect's quad) covers exactly the pixels the corner masks
 * and fills did (Canvas.roundRectCorners): same coverage in every pixel, so the picture can't change (QA R20).
 */
class HudBoxQuadTest {
	private static int alpha(float coverage) {
		return Math.round(coverage * 255);
	}

	@Test
	void oneQuadIsTheCornersAndFillsPixelForPixel() {
		for (int w = 1; w <= 70; w += 3) {
			for (int h = 1; h <= 50; h += 2) {
				for (int radius = 1; radius <= 12; radius++) {
					// Both paths clamp the radius the same way first (Canvas: Math.min(r, Math.min(w, h) / 2)).
					int r = Math.min(radius, Math.min(w, h) / 2);
					if (r <= 0) {
						continue;
					}
					for (int py = 0; py < h; py++) {
						for (int px = 0; px < w; px++) {
							int quad = alpha(Sdf.coverage(MaskAtlas.roundRectDistance(px + 0.5F, py + 0.5F, w, h, Math.min(r, Math.min(w, h) / 2.0F))));
							int pieces = 255;
							boolean left = px < r, right = px >= w - r, top = py < r, bottom = py >= h - r;
							if ((left || right) && (top || bottom)) {
								// The corner mask, mirrored for the right and bottom corners (Canvas.cornersAndFills).
								int cx = left ? px : w - 1 - px;
								int cy = top ? py : h - 1 - py;
								float dx = r - (cx + 0.5F);
								float dy = r - (cy + 0.5F);
								pieces = alpha(Sdf.coverage((float) Math.sqrt(dx * dx + dy * dy) - r));
							}
							assertEquals(pieces, quad, "w=" + w + " h=" + h + " r=" + r + " at " + px + "," + py);
						}
					}
				}
			}
		}
	}
}

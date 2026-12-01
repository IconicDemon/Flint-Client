package com.flintclient.client.control.hud;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * A server's sidebar logo: a negative-advance space glyph, then a wide bitmap glyph, so Minecraft measures the title as almost
 * nothing while the logo draws far left of the column. The moved sidebar's rectangle covers what really draws.
 */
class SidebarExtentTest {
	@Test
	void aNegativeAdvanceLogoDrawsLeftOfItsPen() {
		float[] out = new float[2];
		// Space glyph -46, then the 48-pixel logo (advance 49): measured width 3, drawn from -46 to 3.
		VanillaAreas.drawnExtent(new float[] {-46, 49}, 2, out, 0);
		assertEquals(-46, out[0], 0.001F);
		assertEquals(3, out[1], 0.001F);
		// Plain text: from its pen to its width.
		VanillaAreas.drawnExtent(new float[] {6, 6, 2}, 3, out, 0);
		assertEquals(0, out[0], 0.001F);
		assertEquals(14, out[1], 0.001F);
		// Only spacing (an empty line): nothing drawn.
		VanillaAreas.drawnExtent(new float[] {-8, -8}, 2, out, 0);
		assertEquals(0, out[0], 0.001F);
		assertEquals(0, out[1], 0.001F);
		// A logo pulled back over text drawn before it.
		VanillaAreas.drawnExtent(new float[] {6, 6, -30, 40}, 4, out, 0);
		assertEquals(-18, out[0], 0.001F);
		assertEquals(22, out[1], 0.001F);
	}

	@Test
	void theSidebarRectangleCoversTheWholeLogo() {
		// Plain text: exactly Minecraft's own rectangle.
		HudRect plain = VanillaAreas.sidebar(854, 472, 40, 3);
		HudRect same = VanillaAreas.sidebar(854, 472, 40, 3, 0, 40);
		assertEquals(plain, same);
		assertEquals(854 - 40 - 5, plain.x(), 0.001F);
		assertEquals(44, plain.width(), 0.001F);
		// The logo measured as 3 units wide but drawing from -46: the rectangle starts 46 units further left.
		HudRect logo = VanillaAreas.sidebar(854, 472, 3, 3, -46, 3);
		assertEquals(854 - 3 - 3 - 46 - 2, logo.x(), 0.001F);
		assertEquals(46 + 3 + 4, logo.width(), 0.001F);
		assertEquals(plain.y(), logo.y(), 0.001F);
		assertEquals(plain.height(), logo.height(), 0.001F);
	}
}

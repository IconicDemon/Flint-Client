package com.flintclient.client.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** {@link GuiScaleState#ratio}: Flint's pixels per GUI unit never assume the window's whole GUI scale is framebuffer / GUI size. */
class GuiScaleRatioTest {
	private static final float EPS = 1e-5F;

	@Test
	void wholeScalesAreUnchanged() {
		// Minecraft's own sizes: ceil(framebuffer / scale), odd widths included.
		assertEquals(2.0F, GuiScaleState.ratio(0, 0, false, 1920, 960, 2), EPS);
		assertEquals(3.0F, GuiScaleState.ratio(0, 0, false, 1921, 641, 3), EPS);
		assertEquals(2.0F, GuiScaleState.ratio(0, 0, false, 1366, 683, 2), EPS);
		assertEquals(1.0F, GuiScaleState.ratio(0, 0, false, 854, 854, 1), EPS);
		assertEquals(1.0F, GuiScaleState.ratio(0, 0, false, 0, 0, 0), EPS);
	}

	@Test
	void flintsOwnHalfStepUsesTheGuiSize() {
		assertEquals(2.5F, GuiScaleState.ratio(2.5, 0, false, 1920, 768, 3), EPS);
		assertEquals(1366F / 547, GuiScaleState.ratio(2.5, 0, false, 1366, 547, 3), EPS);
	}

	@Test
	void anotherModsFractionDrawnStraightToTheWindow() {
		// Better GUI Scale at 2.5: the window keeps the whole step above (3), the GUI is 1920 / 2.5 = 768 units wide.
		assertEquals(2.5F, GuiScaleState.ratio(0, 2.5, false, 1920, 768, 3), EPS);
		assertEquals(1.5F, GuiScaleState.ratio(0, 1.5, false, 1920, 1280, 2), EPS);
		// Its exact scale, not the rounded-up GUI size: 1366 / 2.5 = 546.4 is projected, 547 units are reported.
		assertEquals(2.5F, GuiScaleState.ratio(0, 2.5, false, 1366, 547, 3), EPS);
		assertEquals(0.5F, GuiScaleState.ratio(0, 0.5, false, 1920, 3840, 1), EPS);
	}

	@Test
	void anotherModsSupersampledFrameIsItsPicturesPixels() {
		// Drawn into its own picture at the whole scale (GUI width × 3), then stretched over the window.
		assertEquals(3.0F, GuiScaleState.ratio(0, 2.5, true, 1920, 768, 3), EPS);
		assertEquals(2.0F, GuiScaleState.ratio(0, 1.5, true, 1920, 1280, 2), EPS);
	}

	@Test
	void anUnknownModsGuiSizeIsFollowed() {
		// Nothing reported the fraction, but the GUI size isn't ceil(framebuffer / whole scale): the real ratio.
		assertEquals(2.5F, GuiScaleState.ratio(0, 0, false, 1920, 768, 3), EPS);
		assertEquals(2.5F, GuiScaleState.ratio(0, 0, false, 1920, 768, 2), EPS);
		assertEquals(1.5F, GuiScaleState.ratio(0, 0, false, 1920, 1280, 2), EPS);
		assertEquals(1920F / 1281, GuiScaleState.ratio(0, 0, false, 1920, 1281, 2), EPS);
	}
}

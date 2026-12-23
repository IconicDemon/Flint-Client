package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.flintclient.client.render.Pixels;
import org.junit.jupiter.api.Test;

/** The preview stages' picture is cover-fit: it fills any box, centre-cropped, never stretched, and opaque. */
class PreviewBackdropTest {
	/** 16 x 9: left half red, right half blue; top row white. */
	private static Pixels picture() {
		int[] argb = new int[16 * 9];
		for (int y = 0; y < 9; y++) {
			for (int x = 0; x < 16; x++) {
				argb[y * 16 + x] = y == 0 ? 0xFFFFFFFF : x < 8 ? 0xFFFF0000 : 0xFF0000FF;
			}
		}
		return new Pixels(16, 9, argb);
	}

	@Test
	void bundledPicturesAreTheTwoSizes() throws Exception {
		String[] names = {"day.jpg", "day_small.jpg"};
		int[] widths = {1920, 960};
		for (int i = 0; i < names.length; i++) {
			try (java.io.InputStream in = PreviewBackdrop.class.getResourceAsStream("/assets/flintclient/textures/gui/preview/" + names[i])) {
				org.junit.jupiter.api.Assertions.assertNotNull(in, names[i]);
				java.awt.image.BufferedImage image = javax.imageio.ImageIO.read(in);
				assertEquals(widths[i], image.getWidth(), names[i]);
				assertEquals(widths[i] * 9 / 16, image.getHeight(), names[i]);
			}
		}
	}

	@Test
	void fillsEveryBoxOpaque() {
		for (int[] box : new int[][] {{1, 1}, {7, 3}, {320, 90}, {90, 320}, {1000, 160}, {16, 9}, {33, 400}}) {
			int[] out = PreviewBackdrop.cover(picture(), box[0], box[1], PreviewBackdrop.FOCUS_Y);
			assertEquals(box[0] * box[1], out.length);
			for (int p : out) {
				assertEquals(0xFF, p >>> 24, "opaque");
			}
		}
	}

	@Test
	void sameSizeIsTheSamePicture() {
		Pixels p = picture();
		int[] out = PreviewBackdrop.cover(p, 16, 9, 0.5F);
		for (int i = 0; i < out.length; i++) {
			assertEquals(p.argb()[i], out[i]);
		}
	}

	@Test
	void tallBoxIsCroppedAcrossNotSqueezed() {
		// 9 x 9 from 16 x 9: the middle columns, so the left edge is still red and the right edge blue (not one mix).
		int[] out = PreviewBackdrop.cover(picture(), 9, 9, 0.5F);
		assertEquals(0xFFFF0000, out[9 * 4]);
		assertEquals(0xFF0000FF, out[9 * 4 + 8]);
	}

	@Test
	void wideBoxKeepsTheTopAtFocusZero() {
		// 32 x 9 from 16 x 9 is 2x: rows 0..4.5 of the picture, the white top row shown at the top.
		int[] out = PreviewBackdrop.cover(picture(), 32, 9, 0);
		assertEquals(0xFFFFFFFF, out[0]);
	}
}

package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.Test;

class CapeSamplingTest {
	/** A painted cape at {@code scale} px per unit: dark gradients with thin light curves (Crimson Bloom's kind of art). */
	private static int[] painted(int scale, long seed) {
		int w = 64 * scale;
		int h = 32 * scale;
		Random random = new Random(seed);
		int[] argb = new int[w * h];
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int base = 20 + (x * 40 / w) + (y * 30 / h) + random.nextInt(6);
				double d = Math.hypot(x - w / 6.0, y - h / 3.0);
				boolean line = Math.abs(Math.sin(d / (scale * 0.7))) < 0.08;
				int r = line ? 230 : base + 10;
				int g = line ? 220 : base + random.nextInt(5);
				int b = line ? 225 : base + 20 + random.nextInt(5);
				argb[y * w + x] = 0xFF000000 | r << 16 | g << 8 | b;
			}
		}
		return argb;
	}

	/** Pixel art: 64×32 with a small palette, every pixel its own. */
	private static int[] pixelArt(long seed) {
		Random random = new Random(seed);
		int[] palette = {0xFF1D1D2B, 0xFFB02E26, 0xFFF9FFFE, 0xFF3C44AA, 0xFF5E7C16, 0xFFF9801D, 0x00000000};
		int[] argb = new int[64 * 32];
		for (int i = 0; i < argb.length; i++) {
			argb[i] = palette[random.nextInt(palette.length)];
		}
		return argb;
	}

	/** {@code src} ({@code w × h}) enlarged {@code k} times, block for block (nearest neighbour). */
	private static int[] enlarge(int[] src, int w, int h, int k) {
		int[] out = new int[w * k * h * k];
		for (int y = 0; y < h * k; y++) {
			for (int x = 0; x < w * k; x++) {
				out[y * w * k + x] = src[(y / k) * w + x / k];
			}
		}
		return out;
	}

	@Test
	void hdArtIsSmooth() {
		assertTrue(CapeSampling.smooth(painted(32, 1), 2048, 1024), "32 px per unit painted art");
		assertTrue(CapeSampling.smooth(painted(16, 2), 1024, 512), "16 px per unit painted art");
	}

	@Test
	void pixelArtStaysNearest() {
		assertFalse(CapeSampling.smooth(pixelArt(3), 64, 32), "Minecraft's 64x32 cape");
		assertFalse(CapeSampling.smooth(enlarge(pixelArt(4), 64, 32, 2), 128, 64), "128x64 pixel art");
		assertFalse(CapeSampling.smooth(painted(4, 5), 256, 128), "4 px per unit: drawn as pixel art");
	}

	@Test
	void blockUpscaledPixelArtStaysNearest() {
		// A 64x32 cape uploaded at 8x, 16x and 32x: every 8/16/32 block one colour, so its real detail is 1 px per unit.
		for (int k : new int[] {8, 16, 32}) {
			assertFalse(CapeSampling.smooth(enlarge(pixelArt(6), 64, 32, k), 64 * k, 32 * k), "64x32 enlarged " + k + "x");
		}
		// 4 px per unit art enlarged 8x (a 2048x1024 file): still pixel art.
		assertFalse(CapeSampling.smooth(enlarge(painted(4, 7), 256, 128, 8), 2048, 1024), "4 px per unit enlarged 8x");
		// Painted 16 px per unit art enlarged 2x is still HD art (16 real px per unit).
		assertTrue(CapeSampling.smooth(enlarge(painted(16, 8), 1024, 512, 2), 2048, 1024), "16 px per unit enlarged 2x");
	}

	@Test
	void eightPixelsPerUnitDecidedByColours() {
		assertTrue(CapeSampling.smooth(painted(8, 9), 512, 256), "painted at 8 px per unit");
		assertFalse(CapeSampling.smooth(enlarge(enlarge(pixelArt(10), 64, 32, 8), 512, 256, 1), 512, 256), "pixel art at 8x");
		// Flat-shaded pixel art drawn at 8 px per unit (few colours, every pixel its own): nearest.
		Random random = new Random(11);
		int[] flat = new int[512 * 256];
		int[] palette = {0xFF101010, 0xFF802020, 0xFFE0E0E0, 0xFF203080};
		for (int i = 0; i < flat.length; i++) {
			flat[i] = palette[random.nextInt(palette.length)];
		}
		assertFalse(CapeSampling.smooth(flat, 512, 256));
	}

	@Test
	void onlyTheCapeRegionCounts() {
		// HD art on the cape region, the elytra area left transparent: still HD art.
		int[] argb = painted(32, 12);
		for (int y = 0; y < 1024; y++) {
			for (int x = 22 * 32; x < 2048; x++) {
				argb[y * 2048 + x] = 0;
			}
		}
		assertTrue(CapeSampling.smooth(argb, 2048, 1024));
	}

	@Test
	void oddSizesAreNotSmooth() {
		assertFalse(CapeSampling.smooth(new int[100 * 50], 100, 50));
		assertFalse(CapeSampling.smooth(new int[10], 2048, 1024));
	}

	@Test
	void modelTextures() {
		assertFalse(CapeSampling.smoothModel(pixelArt(13), 64, 32), "small pixel-art texture");
		int[] hat = enlarge(pixelArt(14), 64, 32, 8);
		assertFalse(CapeSampling.smoothModel(hat, 512, 256), "pixel art enlarged 8x");
		assertTrue(CapeSampling.smoothModel(painted(8, 15), 512, 256), "painted 512x256");
	}

	@Test
	void bleedColoursTransparentEdgesOnly() {
		// 4x3: a red pixel and a blue pixel; the transparent pixels beside them take their colour, alpha stays 0.
		int t = 0x00000000;
		int red = 0xFFFF0000;
		int blue = 0xFF0000FF;
		int[] px = {
			t, red, t, t,
			t, t, t, blue,
			t, t, t, t,
		};
		int[] out = CapeSampling.bleed(px, 4, 3, 0xFF000000);
		assertEquals(0x00FF0000, out[0]);
		assertEquals(red, out[1]);
		assertEquals(0x00FF0000, out[2] & 0x00FF0000);
		assertEquals(0x0000FF00 & out[2], 0);
		assertEquals(0x00FF0000, out[5]);
		assertEquals(blue, out[7]);
		assertEquals(0x000000FF, out[11]);
		assertEquals(0x000000FF, out[6]);
		assertEquals(0, out[8], "far from anything visible: unchanged");
		for (int i = 0; i < out.length; i++) {
			assertEquals(px[i] >>> 24, out[i] >>> 24, "alpha unchanged at " + i);
		}
		// Nothing to bleed: the same array.
		int[] opaque = {red, blue, red, blue};
		assertSame(opaque, CapeSampling.bleed(opaque, 2, 2, 0xFF000000));
	}

	@Test
	void bleedInTheGameLayout() {
		// RGBA bytes read as little-endian ints (0xAABBGGRR): alpha is still the top byte; the colour moves as a whole.
		int t = 0;
		int c = 0xFF336699;
		int[] out = CapeSampling.bleed(new int[] {c, t}, 2, 1, 0xFF000000);
		assertArrayEquals(new int[] {c, 0x00336699}, out);
		// Alpha in the low byte (a big-endian RGBA layout).
		int[] low = CapeSampling.bleed(new int[] {0x336699FF, 0}, 2, 1, 0x000000FF);
		assertArrayEquals(new int[] {0x336699FF, 0x33669900}, low);
	}

	@Test
	void stillHdCapesOf8To16PxPerUnitAreDoubled() {
		// Bug 8 (1.0.9): a Dawn-size still HD cape (1024 x 512, 16 px per unit) is uploaded at 2048 x 1024, texel for texel.
		assertTrue(CapeSampling.doubles(1024, 512, true, false, true));
		assertTrue(CapeSampling.doubles(512, 256, true, false, true), "8 px per unit painted art");
		assertFalse(CapeSampling.doubles(1024, 512, false, false, true), "pixel art keeps nearest at its own size");
		assertFalse(CapeSampling.doubles(1024, 512, true, true, true), "an animated cape: its frames are written at their own size");
		assertFalse(CapeSampling.doubles(2048, 1024, true, false, true), "32 px per unit is already the most a cape is drawn at");
		assertFalse(CapeSampling.doubles(64, 32, true, false, true));
		assertFalse(CapeSampling.doubles(1000, 512, true, false, true), "not a 64 x 32 multiple");
	}

	@Test
	void stillHdCapesAreNotDoubledWhereMinecraftDrawsCapesNearest() {
		// 1.21.1 and 1.19.x reset every cape texture to nearest at each draw: doubling would only take 4x the memory there.
		assertTrue(CapeSampling.doubles(1024, 512, true, false, true));
		assertFalse(CapeSampling.doubles(1024, 512, true, false, false));
		assertFalse(CapeSampling.doubles(512, 256, true, false, false));
		// The line's own rule (CapeMagnification, replaced in src/mc12101 for 1.21.1, 1.19.2 and 1.19) decides the short form.
		assertEquals(CapeMagnification.AS_SAMPLED, CapeSampling.doubles(1024, 512, true, false));
	}

	@Test
	void doubledIsEveryTexelAsATwoByTwoBlockAndItsMipmapIsThePictureItself() {
		int[] px = {1, 2, 3, 4, 5, 6};
		int[] d = CapeSampling.doubled(px, 3, 2);
		assertArrayEquals(new int[] {1, 1, 2, 2, 3, 3, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 4, 4, 5, 5, 6, 6}, d);
		// The next mipmap level (each 2 x 2 block averaged) is the original picture: from further away it looks as before.
		Random random = new Random(8);
		int w = 64;
		int h = 32;
		int[] art = new int[w * h];
		for (int i = 0; i < art.length; i++) {
			art[i] = 0xFF000000 | random.nextInt(0x1000000);
		}
		int[] big = CapeSampling.doubled(art, w, h);
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int p = art[y * w + x];
				for (int k = 0; k < 4; k++) {
					assertEquals(p, big[(y * 2 + k / 2) * w * 2 + x * 2 + k % 2]);
				}
			}
		}
	}
}

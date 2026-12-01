package com.flintclient.client.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MenuWallpaperTest {
	private static void assertCover(int w, int h, float u, float v, float vw, float vh) {
		float[] crop = MenuWallpaper.cover(w, h, 2560, 1440, new float[4]);
		assertEquals(u, crop[0], 0.05, "u for " + w + "x" + h);
		assertEquals(v, crop[1], 0.05, "v for " + w + "x" + h);
		assertEquals(vw, crop[2], 0.05, "visible width for " + w + "x" + h);
		assertEquals(vh, crop[3], 0.05, "visible height for " + w + "x" + h);
		// Never stretched: the part shown has the window's shape.
		assertEquals(w / (float) h, crop[2] / crop[3], 0.002, "aspect for " + w + "x" + h);
	}

	@Test
	void coversEverySizeWithoutStretching() {
		assertCover(1920, 1080, 0, 0, 2560, 1440);
		assertCover(854, 480, 0, 0.56F, 2560, 1438.88F);
		assertCover(3840, 2160, 0, 0, 2560, 1440);
		// Ultrawide: full width, top and bottom cropped evenly.
		assertCover(3440, 1440, 0, 184.19F, 2560, 1071.63F);
		// 16:10 and 4:3: full height, the sides cropped evenly.
		assertCover(1920, 1200, 128, 0, 2304, 1440);
		assertCover(1600, 1200, 320, 0, 1920, 1440);
		// Very small and very tall windows stay inside the picture.
		float[] tall = MenuWallpaper.cover(10, 4000, 2560, 1440, new float[4]);
		assertTrue(tall[0] >= 0 && tall[0] + tall[2] <= 2560.01F && tall[3] <= 1440);
	}

	@Test
	void theVignetteIsClearInTheMiddleAndDarkestInTheCorners() {
		int[] v = MenuWallpaper.vignettePixels(64);
		int centre = v[32 * 64 + 32] >>> 24;
		int edge = v[32 * 64] >>> 24;
		int corner = v[0] >>> 24;
		assertEquals(0, centre);
		assertTrue(edge > centre && corner > edge, centre + " < " + edge + " < " + corner);
		assertEquals(255, corner);
	}

	@Test
	void onlyALaunchTheAppNamedOneForShowsIt(@TempDir Path dir) throws Exception {
		Path config = dir.resolve("flint-performance.json");
		assertNull(MenuWallpaper.named(config), "no config");
		Files.writeString(config, "{\"ui\":{\"theme\":\"ember\"}}", StandardCharsets.UTF_8);
		assertNull(MenuWallpaper.named(config), "an older app");
		Files.writeString(config, "{\"ui\":{\"theme\":\"ember\",\"wallpaper\":\"03_moon_lake\"}}", StandardCharsets.UTF_8);
		assertEquals("03_moon_lake", MenuWallpaper.named(config));
		Files.writeString(config, "{ broken", StandardCharsets.UTF_8);
		assertNull(MenuWallpaper.named(config), "a broken file");
	}

	@Test
	void resamplingToTheSameSizeKeepsEveryPixel() {
		int[] px = new int[16 * 9];
		for (int i = 0; i < px.length; i++) {
			px[i] = 0xFF000000 | i * 977 & 0xFFFFFF;
		}
		int[] out = MenuWallpaper.resample(px, 16, 9, 0, 0, 16, 9, 16, 9);
		org.junit.jupiter.api.Assertions.assertArrayEquals(px, out, "texel for pixel: nothing blended");
	}

	@Test
	void shrinkingAveragesTheAreaEachPixelCovers() {
		// A 4 x 2 checker of black and white columns halved: every pixel covers one of each, so it is their average.
		int[] px = {0xFF000000, 0xFFFFFFFF, 0xFF000000, 0xFFFFFFFF, 0xFF000000, 0xFFFFFFFF, 0xFF000000, 0xFFFFFFFF};
		int[] out = MenuWallpaper.resample(px, 4, 2, 0, 0, 4, 2, 2, 1);
		for (int c : out) {
			assertEquals(0xFF808080, c, Integer.toHexString(c));
		}
		// A hard edge on a whole-pixel boundary stays hard when shrunk by a whole factor.
		int[] edge = {0xFF000000, 0xFF000000, 0xFFFFFFFF, 0xFFFFFFFF};
		int[] halved = MenuWallpaper.resample(edge, 4, 1, 0, 0, 4, 1, 2, 1);
		assertEquals(0xFF000000, halved[0]);
		assertEquals(0xFFFFFFFF, halved[1]);
	}

	@Test
	void thePixelArtGridIsEnlargedByTheSmallestWholeFactorThatCovers() {
		// The bundled pictures are 640 x 360.
		assertEquals(3, MenuWallpaper.wholeScale(1920, 1080, 640, 360));
		assertEquals(4, MenuWallpaper.wholeScale(2560, 1440, 640, 360));
		assertEquals(6, MenuWallpaper.wholeScale(3840, 2160, 640, 360));
		assertEquals(2, MenuWallpaper.wholeScale(1280, 720, 640, 360));
		assertEquals(2, MenuWallpaper.wholeScale(854, 480, 640, 360));
		assertEquals(3, MenuWallpaper.wholeScale(1366, 768, 640, 360));
		assertEquals(3, MenuWallpaper.wholeScale(1600, 900, 640, 360));
		assertEquals(4, MenuWallpaper.wholeScale(1920, 1200, 640, 360));
		assertEquals(6, MenuWallpaper.wholeScale(3440, 1440, 640, 360));
		// A stray pixel over a whole factor doesn't jump to the next one.
		assertEquals(3, MenuWallpaper.wholeScale(1921, 1081, 640, 360));
		// A picture larger than the window is shrunk instead.
		assertEquals(0, MenuWallpaper.wholeScale(600, 340, 640, 360));
	}

	private static int[] picture(int w, int h) {
		int[] px = new int[w * h];
		java.util.Random random = new java.util.Random(5);
		for (int i = 0; i < px.length; i++) {
			px[i] = 0xFF000000 | random.nextInt(0x1000000);
		}
		return px;
	}

	/** Every window pixel is its block's source pixel exactly: k x k squares, no blend and no seam, centred. */
	private static void assertBlocks(int winW, int winH, int scale, int slack) {
		int[] px = picture(640, 360);
		int w = winW + slack;
		int h = winH + slack;
		int[] out = MenuWallpaper.scaled(px, 640, 360, w, h, winW, winH);
		assertEquals(w * h, out.length);
		int k = MenuWallpaper.wholeScale(winW, winH, 640, 360);
		assertEquals(scale, k, winW + "x" + winH);
		int offX = Math.floorDiv(k * 640 - winW, 2);
		int offY = Math.floorDiv(k * 360 - winH, 2);
		for (int y = 0; y < winH; y++) {
			for (int x = 0; x < winW; x++) {
				int sx = Math.clamp(Math.floorDiv(x + offX, k), 0, 639);
				int sy = Math.clamp(Math.floorDiv(y + offY, k), 0, 359);
				if (out[y * w + x] != px[sy * 640 + sx]) {
					org.junit.jupiter.api.Assertions.fail(winW + "x" + winH + ": pixel " + x + "," + y);
				}
			}
		}
		// Centred: the crop on each side differs by at most a pixel.
		assertTrue(Math.abs((k * 640 - winW) - 2 * offX) <= 1 && Math.abs((k * 360 - winH) - 2 * offY) <= 1);
	}

	@Test
	void everyBlockIsSharpAtEveryWindowSize() {
		assertBlocks(1920, 1080, 3, 2);
		assertBlocks(1920, 1080, 3, 4);
		assertBlocks(2560, 1440, 4, 3);
		assertBlocks(3840, 2160, 6, 2);
		assertBlocks(1366, 768, 3, 2);
		assertBlocks(1280, 720, 2, 1);
		assertBlocks(3440, 1440, 6, 2);
		assertBlocks(1600, 1200, 4, 2);
		int[] px = picture(640, 360);
		// Centred on the window, not on the larger area drawn: at 2560 x 1440 (exactly 4x) no column is cropped on either side.
		int[] wide = MenuWallpaper.scaled(px, 640, 360, 2565, 1445, 2560, 1440);
		assertEquals(px[0], wide[0]);
		assertEquals(px[639], wide[2559]);
		assertEquals(px[1], wide[4]);
		// 1920 x 1080 is exactly 3x: the picture's top-left block starts at the window's top-left pixel.
		int[] out = MenuWallpaper.scaled(px, 640, 360, 1922, 1082, 1920, 1080);
		assertEquals(px[0], out[0]);
		assertEquals(px[0], out[2 * 1922 + 2]);
		assertEquals(px[1], out[3]);
		assertEquals(px[640], out[3 * 1922]);
	}

	@Test
	void aFullResolutionPictureIsResampledNotEnlargedByWholeFactors() {
		int[] px = picture(1920, 1080);
		// At its own size: every pixel as it is.
		int[] same = MenuWallpaper.scaled(px, 1920, 1080, 1922, 1082, 1920, 1080);
		for (int y = 0; y < 1080; y += 7) {
			for (int x = 0; x < 1920; x += 7) {
				assertEquals(px[y * 1920 + x], same[y * 1922 + x], x + "," + y);
			}
		}
		assertEquals(0, MenuWallpaper.PIXEL_ART_W < 1920 ? 0 : 1, "1920 wide is not pixel art");
	}
}

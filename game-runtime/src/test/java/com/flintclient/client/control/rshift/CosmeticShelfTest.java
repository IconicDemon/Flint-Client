package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.feature.AnimatedCapeFixture;
import com.flintclient.client.control.feature.CapeFrames;
import com.flintclient.client.control.store.CapeAnimation;
import com.flintclient.client.control.store.StoreEndpoint;
import com.google.gson.JsonParser;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** An animated cape's reel: its scale, its layout (frames side by side) and where each frame's front lands in it. */
class CosmeticShelfTest {
	private static CapeAnimation animation(int scale, int frames) {
		int[] durations = new int[frames];
		Arrays.fill(durations, 50);
		return CapeAnimation.parse(JsonParser.parseString(AnimatedCapeFixture.animationJson(scale, durations,
			AnimatedCapeFixture.strips(scale, frames), AnimatedCapeFixture.BUCKET)), StoreEndpoint.defaults());
	}

	@Test
	void reelsKeepTheirScaleWithinOneCapesBudget() {
		// 8 frames at 16 px per unit: 1.25 MiB, kept as they are; 8 HD ones at 32: 5 MiB, as they are; 120 frames at 16 would
		// take 19 MiB: halved.
		assertEquals(16, CosmeticShelf.reelScale(animation(16, 8)));
		assertEquals(32, CosmeticShelf.reelScale(animation(32, 8)));
		assertEquals(8, CosmeticShelf.reelScale(animation(16, 120)));
	}

	@Test
	void framesSitSideBySideWithinTheLargestTexture() {
		CosmeticShelf.Reel eight = new CosmeticShelf.Reel("k", animation(16, 8), 16);
		assertEquals(8, eight.cols);
		assertEquals(8 * 160, eight.width);
		assertEquals(256, eight.height);
		assertEquals(8L * 160 * 256 * 4, eight.bytes);
		CosmeticShelf.Reel long8 = new CosmeticShelf.Reel("k", animation(16, 120), 8);
		assertEquals(4096 / 80, long8.cols);
		assertEquals(3 * 128, long8.height);
		assertTrue(long8.width <= CosmeticShelf.MAX_SIDE && long8.bytes <= CosmeticShelf.MOTION_BYTES);
		// Frame 51 starts the second row.
		assertEquals(0, long8.u(51));
		assertEquals(128, long8.v(51));
		assertEquals(80 * 3, long8.u(54));
	}

	@Test
	void anHdTileGetsFramesAtTheSizeItShowsThem() {
		// Crimson Bloom's shape: 60 frames at 32 px per unit. A tile showing its front 71 x 113 gets exactly that (not the 80 x 128
		// of the 8 px per unit card strips), cut at 16 (256 tall: at least twice 113) then area-averaged to it.
		CapeAnimation hd = animation(32, 60);
		int[] size = CosmeticShelf.tileSize(hd, 71, 113);
		assertEquals(71, size[0]);
		assertEquals(113, size[1]);
		assertEquals(16, CosmeticShelf.cutScale(hd, 71, 113));
		assertEquals(32, CosmeticShelf.cutScale(hd, 100, 160));
		assertEquals(8, CosmeticShelf.cutScale(hd, 40, 64));
		assertEquals(32, CosmeticShelf.cutScale(hd, 300, 480));
		CosmeticShelf.Reel reel = new CosmeticShelf.Reel("k", hd, 8, 71, 113, true);
		assertTrue(reel.exact && reel.smooth);
		assertEquals(71, reel.frameW);
		assertEquals(113, reel.frameH);
		assertTrue(reel.width <= CosmeticShelf.MAX_SIDE && reel.height <= CosmeticShelf.MAX_SIDE);
		// Larger than the art: the art's own size; past the budget: smaller, within it and the texture's side.
		int[] big = CosmeticShelf.tileSize(hd, 700, 1120);
		assertTrue(big[0] <= 320 && big[1] <= 512);
		assertTrue(60L * big[0] * big[1] * 4 <= CosmeticShelf.SIZED_BYTES);
		// No card strips here: the full ones.
		assertEquals(hd, CosmeticShelf.tileSource(hd, 71, 113));
	}

	@Test
	void anExactFrameIsTheAreaAverageOfItsFront() {
		int scale = 4;
		CapeAnimation a = animation(scale, 3);
		CosmeticShelf.Reel reel = new CosmeticShelf.Reel("k", a, scale, 20, 32, true);
		int[] out = new int[reel.width * reel.height];
		int[] frame = AnimatedCapeFixture.frame(1, 3, scale);
		CosmeticShelf.placeExact(frame, reel, 1, out);
		int[] front = CapeFrames.front(frame, scale);
		int[] expected = CapeFrames.area(front, 40, 64, com.flintclient.client.platform.Texture.WRITE_LAYOUT, 20, 32);
		for (int y = 0; y < 32; y++) {
			for (int x = 0; x < 20; x++) {
				assertEquals(expected[y * 20 + x], out[(reel.v(1) + y) * reel.width + reel.u(1) + x]);
			}
		}
	}

	@Test
	void eachFramesFrontLandsInItsPlace() {
		int scale = 4;
		CosmeticShelf.Reel reel = new CosmeticShelf.Reel("k", animation(scale, 5), scale);
		int[] out = new int[reel.width * reel.height];
		int frameRow = CapeAnimation.ATLAS_WIDTH * scale;
		for (int f = 0; f < 5; f++) {
			int[] frame = AnimatedCapeFixture.frame(f, 5, scale);
			CosmeticShelf.place(frame, reel, f, out);
		}
		for (int f = 0; f < 5; f++) {
			int[] frame = AnimatedCapeFixture.frame(f, 5, scale);
			for (int y = 0; y < CapeFrames.FRONT_HEIGHT * scale; y++) {
				for (int x = 0; x < CapeFrames.FRONT_WIDTH * scale; x++) {
					// The front starts one unit in, one unit down (CapeFrames.front).
					assertEquals(frame[(scale + y) * frameRow + scale + x], out[(reel.v(f) + y) * reel.width + reel.u(f) + x], "frame " + f);
				}
			}
		}
	}

	@Test
	void aPictureIsFittedByItsVisiblePixelsWhateverItsPadding() {
		// 10 x 8, visible pixels only at x 6..8, y 1..3 (the rest transparent or nearly: alpha 8 is padding).
		int[] argb = new int[10 * 8];
		Arrays.fill(argb, 0x08FFFFFF);
		for (int y = 1; y <= 3; y++) {
			for (int x = 6; x <= 8; x++) {
				argb[y * 10 + x] = 0xFF336699;
			}
		}
		assertTrue(Arrays.equals(new int[] {6, 1, 3, 3}, CosmeticShelf.visibleBox(argb, 10, 8)));
		// Nothing visible: the whole picture.
		assertTrue(Arrays.equals(new int[] {0, 0, 10, 8}, CosmeticShelf.visibleBox(new int[80], 10, 8)));
		// Fully opaque: the whole picture.
		int[] full = new int[80];
		Arrays.fill(full, 0xFF000000);
		assertTrue(Arrays.equals(new int[] {0, 0, 10, 8}, CosmeticShelf.visibleBox(full, 10, 8)));
	}
}

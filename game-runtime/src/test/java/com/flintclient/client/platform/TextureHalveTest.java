package com.flintclient.client.platform;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import java.util.Random;
import org.junit.jupiter.api.Test;

/** {@link Texture#halve}'s opaque fast path draws exactly the pixels of the alpha-weighted average it skips. */
class TextureHalveTest {
	/** The alpha-weighted 2×2 average every pixel went through before the fast path (alpha in the top byte, as WRITE_LAYOUT here). */
	static int[] reference(int[] src, int w, int h, int nw, int nh, int as, int s1) {
		int[] out = new int[nw * nh];
		for (int y = 0; y < nh; y++) {
			int y0 = Math.min(h - 1, y * 2);
			int y1 = Math.min(h - 1, y * 2 + 1);
			for (int x = 0; x < nw; x++) {
				int x0 = Math.min(w - 1, x * 2);
				int x1 = Math.min(w - 1, x * 2 + 1);
				int[] p = {src[y0 * w + x0], src[y0 * w + x1], src[y1 * w + x0], src[y1 * w + x1]};
				int a = 0;
				for (int q : p) {
					a += q >>> as & 0xFF;
				}
				if (a == 0) {
					// Transparent: the average colour of those that have one (bled edges), alpha 0.
					int n = 0;
					int[] sum = new int[3];
					for (int q : p) {
						int rgb = q & ~(0xFF << as);
						if (rgb != 0) {
							n++;
							for (int c = 0; c < 3; c++) {
								sum[c] += rgb >>> (s1 + c * 8) & 0xFF;
							}
						}
					}
					int pixel = 0;
					for (int c = 0; n > 0 && c < 3; c++) {
						pixel |= (sum[c] + n / 2) / n << (s1 + c * 8);
					}
					out[y * nw + x] = pixel;
					continue;
				}
				int pixel = (a + 2) / 4 << as;
				for (int c = 0; c < 3; c++) {
					int sh = s1 + c * 8;
					int v = 0;
					for (int q : p) {
						v += (q >>> sh & 0xFF) * (q >>> as & 0xFF);
					}
					pixel |= (v + a / 2) / a << sh;
				}
				out[y * nw + x] = pixel;
			}
		}
		return out;
	}

	@Test
	void opaqueFastPathGivesTheSamePixelsAsTheWeightedAverage() {
		boolean alphaTop = Texture.WRITE_LAYOUT.from(0xFF000000) == 0xFF000000;
		int as = alphaTop ? 24 : 0;
		int s1 = alphaTop ? 0 : 8;
		Random random = new Random(20261120);
		// Sizes of an HD cape's levels (704×544 down), odd ones (an edge pixel used twice), and a mix of fully opaque,
		// half-transparent and transparent pixels, with every channel value somewhere.
		int[][] sizes = {{704, 544}, {352, 272}, {11, 9}, {3, 1}, {1, 1}, {64, 32}};
		for (int[] size : sizes) {
			for (int kind = 0; kind < 4; kind++) {
				int w = size[0];
				int h = size[1];
				int[] src = new int[w * h];
				for (int i = 0; i < src.length; i++) {
					int rgb = random.nextInt() & ~(0xFF << as);
					int alpha = switch (kind) {
						case 0 -> 0xFF;
						case 1 -> random.nextInt(8) == 0 ? random.nextInt(256) : 0xFF;
						case 2 -> random.nextBoolean() ? 0 : 0xFF;
						default -> random.nextInt(256);
					};
					src[i] = rgb | alpha << as;
				}
				int nw = Math.max(1, w / 2);
				int nh = Math.max(1, h / 2);
				assertArrayEquals(reference(src, w, h, nw, nh, as, s1), Texture.halve(src, w, h, nw, nh, new int[nw * nh]),
					"halved " + w + "x" + h + " kind " + kind);
			}
		}
		// Extremes: all white and all black opaque.
		for (int v : new int[] {0xFFFFFFFF, 0xFF << as}) {
			int[] src = new int[16];
			java.util.Arrays.fill(src, v);
			assertArrayEquals(reference(src, 4, 4, 2, 2, as, s1), Texture.halve(src, 4, 4, 2, 2, new int[4]));
		}
	}

	/** withMips: the frame, then every level exactly as the render thread used to halve it level after level. */
	@Test
	void preparedLevelsAreTheLevelsTheRenderThreadWouldMake() {
		Random random = new Random(7);
		for (int[] size : new int[][] {{704, 544}, {176, 136}, {22, 17}}) {
			int w = size[0];
			int h = size[1];
			int[] frame = new int[w * h];
			for (int i = 0; i < frame.length; i++) {
				frame[i] = random.nextInt(4) == 0 ? random.nextInt() : random.nextInt() | 0xFF000000;
			}
			int[] all = Texture.withMips(frame, w, h);
			int at = 0;
			int[] level = frame;
			for (int l = 0; l < 7; l++) {
				int[] got = java.util.Arrays.copyOfRange(all, at, at + w * h);
				assertArrayEquals(level, got, "level " + l + " of " + size[0] + "x" + size[1]);
				at += w * h;
				int nw = Math.max(1, w / 2);
				int nh = Math.max(1, h / 2);
				level = Texture.halve(level, w, h, nw, nh, new int[nw * nh]);
				w = nw;
				h = nh;
			}
			org.junit.jupiter.api.Assertions.assertEquals(at, all.length);
		}
	}
}

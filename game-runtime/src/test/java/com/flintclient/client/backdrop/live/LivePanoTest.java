package com.flintclient.client.backdrop.live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The title's turning view: face sizes, face cameras, file names, and the mesh against the title camera's own projection. */
class LivePanoTest {
	@Test
	void faceSizeFollowsTheWindowHeightOnly() {
		assertEquals(1024, LivePano.bucket(480));
		assertEquals(1280, LivePano.bucket(720));
		assertEquals(1280, LivePano.bucket(768));
		assertEquals(1536, LivePano.bucket(900));
		// Windowed and fullscreen 1080p share one size: F11 needs no new faces.
		assertEquals(1792, LivePano.bucket(1009));
		assertEquals(1792, LivePano.bucket(1080));
		assertEquals(2048, LivePano.bucket(1200));
		assertEquals(2560, LivePano.bucket(1440));
		assertEquals(2816, LivePano.bucket(1600));
		assertEquals(3072, LivePano.bucket(1800));
		// 4K: one face texel a screen pixel at the view's middle (never fewer).
		assertEquals(3584, LivePano.bucket(2160));
		assertTrue(LivePano.bucket(2160) >= 2160 * LivePano.PER_HEIGHT);
		// A game with a small heap keeps to 3072.
		assertEquals(3072, LivePano.bucket(2160, Integer.MAX_VALUE, 2L << 30));
		assertEquals(3584, LivePano.bucket(2160, Integer.MAX_VALUE, 4L << 30));
		// A small GPU texture limit: the largest size that fits.
		assertTrue(LivePano.textureHeight(LivePano.bucket(2160, 2048)) <= 2048);
	}

	@Test
	void faceSizeFollowsTheSharpestPlaceInTheFrame() {
		// 16:9 and 16:10 keep their height's size (their edges are already within EDGE_STRETCH).
		for (int[] s : new int[][] {{1280, 720}, {1366, 768}, {1600, 900}, {1920, 1080}, {1920, 1200}, {2560, 1440}, {2560, 1600},
			{2880, 1800}, {3840, 2160}}) {
			assertEquals(LivePano.bucket(s[1]), LivePano.faceFor(s[0], s[1]), s[0] + "x" + s[1]);
		}
		// Wide windows: sized for their stretched left and right edges, not their height alone.
		assertEquals(2560, LivePano.faceFor(2560, 1080));
		assertEquals(3584, LivePano.faceFor(3440, 1440));
		assertEquals(3584, LivePano.faceFor(3840, 1080));
		// Under the caps: 3072 on a small heap, the GPU's largest texture.
		assertEquals(3072, LivePano.faceFor(3840, 1080, Integer.MAX_VALUE, 2L << 30));
		assertTrue(LivePano.textureHeight(LivePano.faceFor(3840, 1080, 2048, Long.MAX_VALUE)) <= 2048);
		// Every shape under the cap is no softer at its edge than EDGE_STRETCH window pixels a texel.
		for (int[] s : new int[][] {{1280, 720}, {1920, 1080}, {2560, 1080}, {3440, 1440}, {3840, 2160}, {800, 600}}) {
			int n = LivePano.faceFor(s[0], s[1]);
			double f = LivePano.PER_HEIGHT * s[1] / 2;
			double u = s[0] / 2.0;
			assertTrue((f * f + u * u) / f / (n / 2.0) <= LivePano.EDGE_STRETCH, s[0] + "x" + s[1]);
		}
		// Video memory: four faces of the largest size are under 224 MB.
		assertTrue(LivePano.faceBytes(LivePano.MAX_FACE) < 224L << 20);
	}

	@Test
	void stripsCoverEachFaceWithOverlappingSeams() {
		for (int n : new int[] {1024, 1792, 3072, 3584}) {
			assertEquals(0, LivePano.stripTop(n, 0));
			assertEquals(LivePano.textureHeight(n), LivePano.stripBottom(n, LivePano.STRIPS - 1));
			for (int s = 1; s < LivePano.STRIPS; s++) {
				// Each strip starts above where the one before it ends: the seam rows are in both.
				assertTrue(LivePano.stripTop(n, s) <= LivePano.stripBottom(n, s - 1) - 2 * LivePano.SEAM);
				// And a mesh row's edge is at least SEAM rows inside its strip.
				assertTrue(LivePano.rowPixel(n, s * LivePano.STRIP_ROWS) - LivePano.stripTop(n, s) >= LivePano.SEAM);
			}
			// No strip is more than a few MB at 4K.
			for (int s = 0; s < LivePano.STRIPS; s++) {
				assertTrue((long) LivePano.textureWidth(n) * (LivePano.stripBottom(n, s) - LivePano.stripTop(n, s)) * 4 < 8_000_000L);
			}
		}
	}

	@Test
	void stripsHoldEveryQuadAtTheSameTexturePlace() {
		LivePano.Mesh mesh = new LivePano.Mesh();
		LivePano.Strips strips = new LivePano.Strips();
		int n = 1792;
		int th = LivePano.textureHeight(n);
		for (double theta : new double[] {0, 37, 120, 251}) {
			mesh.build(theta, 1920, 1080, n);
			strips.split(mesh, n);
			int total = 0;
			for (int k = 0; k < 4; k++) {
				int inStrips = 0;
				for (int s = 0; s < LivePano.STRIPS; s++) {
					int i = k * LivePano.STRIPS + s;
					inStrips += strips.quads[i];
					int top = LivePano.stripTop(n, s);
					int span = LivePano.stripBottom(n, s) - top;
					for (int q = 0; q < strips.quads[i]; q++) {
						for (int c = 1; c < 8; c += 2) {
							float v = strips.uv[i][q * 8 + c];
							// Inside the strip, with its seam rows to spare for the filter.
							assertTrue(v * span >= 0.5F && v * span <= span - 0.5F, "v " + v + " strip " + s);
						}
					}
				}
				assertEquals(mesh.quads[k], inStrips);
				total += inStrips;
			}
			assertTrue(total > 0);
		}
		assertTrue(th > 0);
	}

	@Test
	void facesAreTallerThanWideWithAGuardBand() {
		int n = 1792;
		assertEquals(1936, LivePano.faceHeight(n));
		assertEquals(1800, LivePano.textureWidth(n));
		assertEquals(1944, LivePano.textureHeight(n));
		LiveRenderer.Camera t = LiveShots.of(LiveShots.Spot.TITLE);
		for (int k = 0; k < 4; k++) {
			LiveRenderer.Camera c = LivePano.faceCamera(k, n);
			assertEquals(t.x, c.x);
			assertEquals(t.y, c.y);
			assertEquals(t.z, c.z);
			assertEquals(t.yaw + 90 * k, c.yaw, 1e-4);
			assertEquals(0, c.pitch);
			// The middle n pixels span exactly 90 degrees.
			double tanY = Math.tan(Math.toRadians(c.fov) / 2);
			double tanX = tanY * LivePano.textureWidth(n) / LivePano.textureHeight(n);
			assertEquals(1.0, tanX * n / LivePano.textureWidth(n), 1e-6);
		}
	}

	@Test
	void fileNamesCarryLookSourceSnowSizeAndFace() {
		assertEquals("pano9-26.4.1-snow-1792-f3.png", LivePano.fileName(9, "26.4.1", true, 1792, 3));
		assertEquals("pano9-game-1280-f0.png", LivePano.fileName(9, "game", false, 1280, 0));
	}

	@Test
	void atZeroDegreesTheMeshIsTheTitleStillsView() {
		int[][] sizes = {{1920, 1080}, {2560, 1080}, {3840, 1080}, {5120, 1440}, {1366, 768}, {1024, 768}, {960, 1080}};
		LiveRenderer.Camera title = LiveShots.of(LiveShots.Spot.TITLE);
		float[] p = new float[3];
		for (int[] s : sizes) {
			int w = s[0];
			int h = s[1];
			int n = LivePano.bucket(h);
			LivePano.Mesh mesh = new LivePano.Mesh();
			mesh.build(0, w, h, n);
			int checked = 0;
			for (int k = 0; k < 4; k++) {
				LiveRenderer.Camera face = LivePano.faceCamera(k, n);
				double yaw = Math.toRadians(face.yaw);
				for (int q = 0; q < mesh.quads[k]; q += 7) {
					for (int corner = 0; corner < 4; corner++) {
						float u = mesh.uv[k][q * 8 + corner * 2];
						float v = mesh.uv[k][q * 8 + corner * 2 + 1];
						// The face point the corner's texture coordinate names, 100 blocks out along its ray.
						double tx = (u * LivePano.textureWidth(n) - LivePano.GUARD) / (n * 0.5) - 1;
						double vMax = LivePano.faceHeight(n) / (double) n;
						double ty = vMax - (v * LivePano.textureHeight(n) - LivePano.GUARD) / (n * 0.5);
						double dx = Math.sin(yaw) + tx * Math.cos(yaw);
						double dz = -Math.cos(yaw) + tx * Math.sin(yaw);
						double len = Math.sqrt(dx * dx + ty * ty + dz * dz);
						float x = (float) (title.x + 100 * dx / len);
						float y = (float) (title.y + 100 * ty / len);
						float z = (float) (title.z + 100 * dz / len);
						if (!LiveRenderer.project(title, w, h, x, y, z, p)) {
							continue;
						}
						// LiveRenderer's pixel coordinates are pixel-centre based; the mesh's are edge based.
						assertEquals(p[0] + 0.5, mesh.xy[k][q * 8 + corner * 2], 0.02, w + "x" + h + " x");
						assertEquals(p[1] + 0.5, mesh.xy[k][q * 8 + corner * 2 + 1], 0.02, w + "x" + h + " y");
						checked++;
					}
				}
			}
			assertTrue(checked > 100, w + "x" + h + " checked " + checked);
		}
	}

	@Test
	void theMeshCoversTheWholeWindowAtEveryAngleAndShape() {
		int[][] sizes = {{1080, 1920}, {1920, 1080}, {3840, 1080}, {1024, 768}};
		for (int[] s : sizes) {
			int w = s[0];
			int h = s[1];
			LivePano.Mesh mesh = new LivePano.Mesh();
			for (int theta = 0; theta < 360; theta += 7) {
				mesh.build(theta, w, h, LivePano.bucket(h));
				// Every probe point of the window lies inside some quad (two triangles each).
				for (int py = 0; py <= 8; py++) {
					for (int px = 0; px <= 8; px++) {
						float x = Math.min(w - 0.5F, Math.max(0.5F, w * px / 8F));
						float y = Math.min(h - 0.5F, Math.max(0.5F, h * py / 8F));
						assertTrue(covered(mesh, x, y), w + "x" + h + " at " + theta + ": " + x + "," + y + " not covered");
					}
				}
			}
		}
	}

	@Test
	void theMeshsStraightEdgesStayWithinAPixelOfTheTrueView() {
		// Inside each quad the GPU interpolates texture coordinates straight across its two triangles; the true view is a
		// perspective one. At sample pixels: the texel the mesh reads against the texel the exact view reads.
		int[][] sizes = {{1920, 1080}, {2560, 1080}, {3840, 1080}, {1366, 768}};
		for (int[] s : sizes) {
			int w = s[0];
			int h = s[1];
			int n = LivePano.bucket(h);
			LivePano.Mesh mesh = new LivePano.Mesh();
			double worst = 0;
			for (int theta = 0; theta < 360; theta += 23) {
				mesh.build(theta, w, h, n);
				for (int py = 1; py < 24; py++) {
					for (int px = 1; px < 48; px++) {
						float x = w * px / 48F + 0.5F;
						float y = h * py / 24F + 0.5F;
						double[] mine = meshTexel(mesh, n, x, y);
						double[] exact = exactTexel(n, theta, w, h, x, y);
						if (mine == null || exact == null || (int) mine[2] != (int) exact[2]) {
							continue;
						}
						// In screen pixels: texels over the local texels-per-pixel (about 1 at the middle, up to 2 at the sides).
						double err = Math.hypot(mine[0] - exact[0], mine[1] - exact[1]);
						worst = Math.max(worst, err / texelsPerPixel(n, theta, w, h, x, y));
					}
				}
			}
			// Half a pixel at 16:9; the far sides of very wide windows are stretched (a texel spans several pixels there).
			double aspect = w / (double) h;
			double limit = aspect > 3 ? 2.5 : aspect > 2 ? 1.0 : 0.6;
			assertTrue(worst < limit, w + "x" + h + ": the mesh is off the true view by " + worst + " px");
		}
	}

	/** The texel (x, y, face) the mesh's triangles give at window point (x, y); null when no quad covers it. */
	private static double @org.jspecify.annotations.Nullable [] meshTexel(LivePano.Mesh mesh, int n, float x, float y) {
		for (int k = 0; k < 4; k++) {
			float[] xy = mesh.xy[k];
			float[] uv = mesh.uv[k];
			for (int q = 0; q < mesh.quads[k]; q++) {
				int a = q * 8;
				int[][] tris = {{0, 1, 2}, {0, 2, 3}};
				for (int[] t : tris) {
					int i0 = a + t[0] * 2;
					int i1 = a + t[1] * 2;
					int i2 = a + t[2] * 2;
					double d = (xy[i1 + 1] - xy[i2 + 1]) * (xy[i0] - xy[i2]) + (xy[i2] - xy[i1]) * (xy[i0 + 1] - xy[i2 + 1]);
					double l0 = ((xy[i1 + 1] - xy[i2 + 1]) * (x - xy[i2]) + (xy[i2] - xy[i1]) * (y - xy[i2 + 1])) / d;
					double l1 = ((xy[i2 + 1] - xy[i0 + 1]) * (x - xy[i2]) + (xy[i0] - xy[i2]) * (y - xy[i2 + 1])) / d;
					double l2 = 1 - l0 - l1;
					if (l0 >= -1e-6 && l1 >= -1e-6 && l2 >= -1e-6) {
						double u = l0 * uv[i0] + l1 * uv[i1] + l2 * uv[i2];
						double v = l0 * uv[i0 + 1] + l1 * uv[i1 + 1] + l2 * uv[i2 + 1];
						return new double[] {u * LivePano.textureWidth(n), v * LivePano.textureHeight(n), k};
					}
				}
			}
		}
		return null;
	}

	/** The texel (edge based) and face the exact view reads at window point (x, y) (the CPU view's math). */
	private static double @org.jspecify.annotations.Nullable [] exactTexel(int n, double theta, int w, int h, double x, double y) {
		LiveRenderer.Camera t = LiveShots.of(LiveShots.Spot.TITLE);
		LivePano.View v = new LivePano.View().set(t.yaw + theta, t.pitch, t.fov, w, h);
		double sx = v.tanX * (2 * x / w - 1);
		double sy = v.tanY * (1 - 2 * y / h);
		double dx = v.fx + sx * v.rx + sy * v.ux;
		double dy = v.fy + sy * v.uy;
		double dz = v.fz + sx * v.rz + sy * v.uz;
		int best = 0;
		double bestDot = -2;
		for (int k = 0; k < 4; k++) {
			double yaw = Math.toRadians(t.yaw + 90.0 * k);
			double d = dx * Math.sin(yaw) - dz * Math.cos(yaw);
			if (d > bestDot) {
				bestDot = d;
				best = k;
			}
		}
		double yaw = Math.toRadians(t.yaw + 90.0 * best);
		double u = (dx * Math.cos(yaw) + dz * Math.sin(yaw)) / bestDot;
		double vv = dy / bestDot;
		double vMax = LivePano.faceHeight(n) / (double) n;
		return new double[] {LivePano.GUARD + (u + 1) * n * 0.5, LivePano.GUARD + (vMax - vv) * n * 0.5, best};
	}

	private static double texelsPerPixel(int n, double theta, int w, int h, double x, double y) {
		double[] a = exactTexel(n, theta, w, h, x, y);
		double[] b = exactTexel(n, theta, w, h, x + 1, y);
		if (a == null || b == null || a[2] != b[2]) {
			return 1;
		}
		return Math.max(0.25, Math.hypot(b[0] - a[0], b[1] - a[1]));
	}

	private static boolean covered(LivePano.Mesh mesh, float x, float y) {
		for (int k = 0; k < 4; k++) {
			float[] xy = mesh.xy[k];
			for (int q = 0; q < mesh.quads[k]; q++) {
				int a = q * 8;
				if (inTriangle(x, y, xy[a], xy[a + 1], xy[a + 2], xy[a + 3], xy[a + 4], xy[a + 5])
					|| inTriangle(x, y, xy[a], xy[a + 1], xy[a + 4], xy[a + 5], xy[a + 6], xy[a + 7])) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean inTriangle(float x, float y, float ax, float ay, float bx, float by, float cx, float cy) {
		float d1 = (x - bx) * (ay - by) - (ax - bx) * (y - by);
		float d2 = (x - cx) * (by - cy) - (bx - cx) * (y - cy);
		float d3 = (x - ax) * (cy - ay) - (cx - ax) * (y - ay);
		boolean neg = d1 < 0 || d2 < 0 || d3 < 0;
		boolean pos = d1 > 0 || d2 > 0 || d3 > 0;
		return !(neg && pos);
	}

	@Test
	void theCpuViewAtZeroMatchesTheMeshsTexturePlacement() {
		// A face texture that is a gradient by column: the CPU view samples the same face column the mesh names.
		int n = 1024;
		int tw = LivePano.textureWidth(n);
		int th = LivePano.textureHeight(n);
		int[][] faces = new int[4][tw * th];
		for (int k = 0; k < 4; k++) {
			for (int i = 0; i < tw * th; i++) {
				faces[k][i] = 0xFF000000 | (k * 60) << 16 | ((i % tw) * 255 / tw) << 8;
			}
		}
		int[] view = LivePano.renderCpu(faces, n, 0, 640, 360, 0);
		// The middle of the view looks along the title's yaw: face 0's middle column.
		int mid = view[180 * 640 + 320];
		assertEquals(0, (mid >> 16) & 255);
		assertEquals(127, (mid >> 8) & 255, 2);
	}

	@Test
	void theVignetteMatchesTheStillsGrade() {
		assertEquals(1.0, LivePano.vignetteShade(0, 0, 0.12F), 1e-9);
		int[] tex = LivePano.vignetteTexture(64, 0.12F);
		assertEquals(0, tex[32 * 64 + 32] >>> 24, 1);
		int corner = tex[0] >>> 24;
		assertEquals(Math.round(255 * (1 - LivePano.vignetteShade(-1 + 1 / 64.0, -1 + 1 / 64.0, 0.12F))), corner, 1);
	}

	@Test
	void aGlideFromATurnedTitleMayTakeLongerButTheMenusOwnStayAsTheyWere() {
		LiveRenderer.Camera title = LiveShots.of(LiveShots.Spot.TITLE);
		for (LiveShots.Spot a : LiveShots.Spot.values()) {
			for (LiveShots.Spot b : LiveShots.Spot.values()) {
				long ms = LiveShots.duration(LiveShots.of(a), LiveShots.of(b));
				assertTrue(ms >= LiveShots.MIN_MS && ms <= LiveShots.MAX_MS, a + "->" + b + " " + ms);
			}
		}
		LiveRenderer.Camera turned = title.copy();
		turned.yaw += 180;
		long ms = LiveShots.duration(turned, LiveShots.of(LiveShots.Spot.SINGLEPLAYER));
		assertTrue(ms > LiveShots.MAX_MS && ms <= LiveShots.MAX_TURN_MS, "turned glide " + ms);
	}
}

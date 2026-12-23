package com.flintclient.client.backdrop.live;

/**
 * The title's turning view: four side faces of a cube drawn once from the TITLE camera's spot (supersampled, kept on disk like
 * the stills), then shown turning as the game's own title panorama does. Each frame the faces are drawn as a fine mesh of
 * textured quads whose corners are the exact projections of the face points through the turned camera (the same pitch,
 * vertical field of view and pixel grid as the TITLE still: at 0 degrees it is that still's view), so any window shape just
 * shows more or less to the sides of the same place. No top or bottom face: at pitch -3 and a vertical field of view of 63 the
 * view stays within -34.5 to +28.5 degrees of the horizon on every window shape, and the side faces, rendered {@link #TALL}
 * times taller than wide, cover +-37 degrees at their corners. Each face has a {@link #GUARD} pixel band of its neighbour's
 * picture round it, so filtering at a seam reads real pixels and the seams can't show. Pure: no Minecraft classes.
 */
public final class LivePano {
	/** Pixels of picture round each face beyond its 90 degrees (cropped by the texture coordinates, read by the filter). */
	public static final int GUARD = 4;
	/** A face's height over its width (its 90 degrees across). */
	public static final double TALL = 1.08;
	/** Face pixels per window pixel of height: 1 / tan(31.5 degrees), one face texel a screen pixel at the face's middle. */
	static final double PER_HEIGHT = 1.632;
	/** Face sizes come in steps of this (windowed and fullscreen 1080p share one: F11 needs no new faces). */
	static final int STEP = 256;
	public static final int MIN_FACE = 1024;
	/** The largest face: a 2160-row window (4K) gets one face texel a screen pixel at the view's middle. */
	public static final int MAX_FACE = 3584;
	/** The largest face for a game with less memory than {@link #ROOMY_HEAP} (four faces of 3584 are 223 MB while drawn). */
	static final int MAX_FACE_SMALL_HEAP = 3072;
	static final long ROOMY_HEAP = 3L << 30;
	/** Mesh cells per face across (even in angle) and down: at 16:9 a cell's straight edges stay within half a pixel of the true view. */
	public static final int COLUMNS = 96;
	public static final int ROWS = 48;
	/** Face points closer than this to the view's sideways plane (cosine to its forward) are never on screen: left out. */
	private static final double NEAR_COS = 0.12;

	private LivePano() {
	}

	/** The face size (pixels across its 90 degrees) for a window {@code h} pixels tall: one size per bucket, aspect never matters. */
	public static int bucket(int h) {
		return bucket(h, Integer.MAX_VALUE);
	}

	/** {@link #bucket(int)} kept inside a GPU's largest texture ({@code maxTexture}, the face's height with its guard band). */
	public static int bucket(int h, int maxTexture) {
		return bucket(h, maxTexture, Long.MAX_VALUE);
	}

	/** {@link #bucket(int, int)} for a game whose heap may grow to {@code maxHeap} bytes (less than {@link #ROOMY_HEAP}: 3072 at most). */
	public static int bucket(int h, int maxTexture, long maxHeap) {
		int max = maxHeap < ROOMY_HEAP ? MAX_FACE_SMALL_HEAP : MAX_FACE;
		int n = Math.max(MIN_FACE, Math.min(max, roundUp(PER_HEIGHT * Math.max(1, h), STEP)));
		while (n > STEP && faceHeight(n) + 2 * GUARD > maxTexture) {
			n -= STEP;
		}
		return n;
	}

	/**
	 * Window pixels a face texel may spread over at the frame's widest edge (where a flat view stretches most): 4K at 16:9 with
	 * its own 1:1 faces has 2.15 there, so no window shape is softer at its edges than that.
	 */
	public static final double EDGE_STRETCH = 2.2;

	/**
	 * The face size for a {@code w × h} window, from the highest pixels per degree anywhere in its frame: at least one texel a
	 * pixel at the middle ({@link #bucket}), and at the left and right edges, where a wide window stretches the view most (5.7
	 * window pixels a texel at 32:9 with faces for its height alone), no more than {@link #EDGE_STRETCH} window pixels a texel
	 * (the face in the worst place, its middle, at n / 2 texels a radian). Kept under the same caps (video memory: four faces of
	 * 3584 are 222 MB, 3072 (163 MB) on a smaller heap; the GPU's largest texture). 16:9 and 16:10 keep their sizes; 21:9 and
	 * 32:9 get larger faces.
	 */
	public static int faceFor(int w, int h, int maxTexture, long maxHeap) {
		int max = maxHeap < ROOMY_HEAP ? MAX_FACE_SMALL_HEAP : MAX_FACE;
		double f = PER_HEIGHT * Math.max(1, h) / 2;
		double u = Math.max(1, w) / 2.0;
		double edge = (f * f + u * u) / f;
		double want = Math.max(2 * f, 2 * edge / EDGE_STRETCH);
		int n = Math.max(MIN_FACE, Math.min(max, roundUp(want, STEP)));
		while (n > STEP && faceHeight(n) + 2 * GUARD > maxTexture) {
			n -= STEP;
		}
		return n;
	}

	/** {@link #faceFor(int, int, int, long)} with no GPU or heap limit (tests, the offline tool). */
	public static int faceFor(int w, int h) {
		return faceFor(w, h, Integer.MAX_VALUE, Long.MAX_VALUE);
	}

	/** Video memory of four faces of size {@code n} on the GPU (4 bytes a texel, their guard bands included). */
	public static long faceBytes(int n) {
		return 4L * 4 * textureWidth(n) * textureHeight(n);
	}

	/** A face's picture height (without its guard band) for a face {@code n} across. */
	public static int faceHeight(int n) {
		return roundUp(TALL * n, 8);
	}

	/** The width of a face's texture: its picture and the guard band either side. */
	public static int textureWidth(int n) {
		return n + 2 * GUARD;
	}

	public static int textureHeight(int n) {
		return faceHeight(n) + 2 * GUARD;
	}

	private static int roundUp(double v, int step) {
		return (int) Math.ceil(v / step - 1e-9) * step;
	}

	/** The title camera (where every face is drawn from, and what turns). */
	public static LiveRenderer.Camera title() {
		return LiveShots.of(LiveShots.Spot.TITLE);
	}

	/**
	 * Face {@code k} (0..3) of size {@code n}: from the title camera's spot, looking level at its yaw + 90 k, its vertical field of
	 * view the face's height with its guard band (so the texture's pixels are square and its middle {@code n} span 90 degrees).
	 */
	public static LiveRenderer.Camera faceCamera(int k, int n) {
		LiveRenderer.Camera t = title();
		double tanY = textureHeight(n) / (double) n;
		LiveRenderer.Camera c = new LiveRenderer.Camera().set(t.x, t.y, t.z, t.yaw + 90.0F * k, 0.0F,
			(float) Math.toDegrees(2 * Math.atan(tanY)), t.focus);
		c.ev = t.ev;
		return c;
	}

	/**
	 * The reflection picture's height for a face texture drawn at {@code scale} internally, so the lake's reflection is as soft
	 * as in the title still of a window {@code windowH} tall drawn at {@code stillScale} (the still's reflection is half its
	 * internal height across 63 degrees; the face's covers its own wider angle at the same density).
	 */
	public static int reflectionHeight(int n, int windowH, float stillScale) {
		LiveRenderer.Camera t = title();
		double tanStill = Math.tan(Math.toRadians(t.fov) / 2);
		double tanFace = textureHeight(n) / (double) n;
		return Math.max(8, (int) Math.round(windowH * stillScale * 0.5 * tanFace / tanStill));
	}

	/** How much smaller the stars are drawn on a face than its height alone would make them (the still's angular size). */
	public static float starScale(int n) {
		LiveRenderer.Camera t = title();
		double tanStill = Math.tan(Math.toRadians(t.fov) / 2);
		double tanFace = textureHeight(n) / (double) n;
		return (float) (tanStill / tanFace);
	}

	/** The window height a face size {@code n} is made for (its bucket's own), for the face's reflection softness. */
	public static int windowHeightOf(int n) {
		return (int) Math.round(n / PER_HEIGHT);
	}

	/**
	 * Draws face {@code k} of size {@code n} (ARGB, {@link #textureWidth} × {@link #textureHeight}) with {@code r}: supersampled at
	 * {@code scale}, without the lens falloff (that is the screen's, put back over the turning view), the reflection as soft as
	 * the still's ({@code reflectionH}, see {@link #reflectionHeight}) and the stars their still size. The renderer's settings
	 * are put back after. The drawing thread only.
	 */
	public static int[] renderFace(LiveRenderer r, int k, int n, float scale, int reflectionH) throws Exception {
		float vignette = r.vignette;
		int reflection = r.reflectionHeight;
		float stars = r.starScale;
		r.vignette = 0;
		r.reflectionHeight = reflectionH;
		r.starScale = starScale(n);
		try {
			return r.render(faceCamera(k, n), textureWidth(n), textureHeight(n), scale, null);
		} finally {
			r.vignette = vignette;
			r.reflectionHeight = reflection;
			r.starScale = stars;
		}
	}

	/** The file a face is kept in: {@code pano<look>-<source>[-snow]-<n>-f<k>.png}. */
	public static String fileName(int look, String sourceKey, boolean snow, int n, int k) {
		return "pano" + look + "-" + sourceKey + (snow ? "-snow" : "") + "-" + n + "-f" + k + ".png";
	}

	// ------------------------------------------------------------------------------------------------------------ the view

	/** The turned camera's basis (as LiveRenderer's view builds it) and its tangents for a w × h window. */
	static final class View {
		double fx;
		double fy;
		double fz;
		double rx;
		double rz;
		double ux;
		double uy;
		double uz;
		double tanX;
		double tanY;

		View set(double yawDeg, double pitchDeg, double fovDeg, int w, int h) {
			double yaw = Math.toRadians(yawDeg);
			double pitch = Math.toRadians(pitchDeg);
			fx = Math.sin(yaw) * Math.cos(pitch);
			fy = Math.sin(pitch);
			fz = -Math.cos(yaw) * Math.cos(pitch);
			rx = Math.cos(yaw);
			rz = Math.sin(yaw);
			// up = right x forward (right has no y)
			ux = -rz * fy;
			uy = rz * fx - rx * fz;
			uz = rx * fy;
			tanY = Math.tan(Math.toRadians(fovDeg) / 2);
			tanX = tanY * w / h;
			return this;
		}
	}

	/**
	 * The mesh of one frame: per face the quads on screen, four corners each (top left, bottom left, bottom right, top right),
	 * window pixels in {@code xy} (x, y pairs) and texture coordinates 0..1 of that face's texture in {@code uv}. Reused frame to
	 * frame (built again only when the angle or the window changes); grown, never per frame.
	 */
	public static final class Mesh {
		public final float[][] xy = new float[4][];
		public final float[][] uv = new float[4][];
		public final int[] quads = new int[4];
		private final View view = new View();
		// The grid's projections: 4 COLUMNS columns round (the last shared with the first) by ROWS + 1 rows.
		private final float[] px = new float[4 * COLUMNS * (ROWS + 1)];
		private final float[] py = new float[4 * COLUMNS * (ROWS + 1)];
		private final boolean[] on = new boolean[4 * COLUMNS * (ROWS + 1)];
		// The face points' directions (per face column: tan across; per row: tan up), and their texture coordinates for face n.
		private final double[] colTan = new double[COLUMNS + 1];
		private final float[] colU = new float[COLUMNS + 1];
		private final float[] rowV = new float[ROWS + 1];
		private int uvFor = -1;
		private double builtTheta = Double.NaN;
		private int builtW;
		private int builtH;
		private int builtN;

		public Mesh() {
			for (int k = 0; k < 4; k++) {
				xy[k] = new float[COLUMNS * ROWS * 8];
				uv[k] = new float[COLUMNS * ROWS * 8];
			}
			for (int j = 0; j <= COLUMNS; j++) {
				colTan[j] = Math.tan(Math.toRadians(-45.0 + 90.0 * j / COLUMNS));
			}
			colTan[0] = -1;
			colTan[COLUMNS] = 1;
		}

		/** Whether {@link #build} would give the same mesh (the same angle, window and face size): nothing to do. */
		public boolean same(double thetaDeg, int w, int h, int n) {
			return thetaDeg == builtTheta && w == builtW && h == builtH && n == builtN;
		}

		/** The view turned {@code thetaDeg} from the title's, in a w × h window, over faces of size {@code n}. */
		public void build(double thetaDeg, int w, int h, int n) {
			if (same(thetaDeg, w, h, n)) {
				return;
			}
			builtTheta = thetaDeg;
			builtW = w;
			builtH = h;
			builtN = n;
			if (uvFor != n) {
				uvFor = n;
				int tw = textureWidth(n);
				int th = textureHeight(n);
				double vMax = faceHeight(n) / (double) n;
				for (int j = 0; j <= COLUMNS; j++) {
					colU[j] = (float) ((GUARD + (colTan[j] + 1) * n * 0.5) / tw);
				}
				for (int r = 0; r <= ROWS; r++) {
					double v = vMax * (1 - 2.0 * r / ROWS);
					rowV[r] = (float) ((GUARD + (vMax - v) * n * 0.5) / th);
				}
			}
			LiveRenderer.Camera t = title();
			View v = view.set(t.yaw + thetaDeg, t.pitch, t.fov, w, h);
			double vMax = faceHeight(n) / (double) n;
			int rows = ROWS + 1;
			for (int k = 0; k < 4; k++) {
				double yaw = Math.toRadians(t.yaw + 90.0 * k);
				double ffx = Math.sin(yaw);
				double ffz = -Math.cos(yaw);
				double frx = Math.cos(yaw);
				double frz = Math.sin(yaw);
				for (int j = 0; j < COLUMNS; j++) {
					double u = colTan[j];
					double dx = ffx + u * frx;
					double dz = ffz + u * frz;
					int col = k * COLUMNS + j;
					for (int r = 0; r < rows; r++) {
						double dy = vMax * (1 - 2.0 * r / ROWS);
						project(v, dx, dy, dz, w, h, col * rows + r);
					}
				}
			}
			for (int k = 0; k < 4; k++) {
				float[] oxy = xy[k];
				float[] ouv = uv[k];
				int q = 0;
				for (int j = 0; j < COLUMNS; j++) {
					int c0 = (k * COLUMNS + j) * rows;
					int c1 = ((k * COLUMNS + j + 1) % (4 * COLUMNS)) * rows;
					for (int r = 0; r < ROWS; r++) {
						int a = c0 + r;
						int b = c0 + r + 1;
						int c = c1 + r + 1;
						int d = c1 + r;
						if (!on[a] || !on[b] || !on[c] || !on[d]) {
							continue;
						}
						float minX = Math.min(Math.min(px[a], px[b]), Math.min(px[c], px[d]));
						float maxX = Math.max(Math.max(px[a], px[b]), Math.max(px[c], px[d]));
						float minY = Math.min(Math.min(py[a], py[b]), Math.min(py[c], py[d]));
						float maxY = Math.max(Math.max(py[a], py[b]), Math.max(py[c], py[d]));
						if (maxX < 0 || minX > w || maxY < 0 || minY > h) {
							continue;
						}
						int at = q * 8;
						oxy[at] = px[a];
						oxy[at + 1] = py[a];
						oxy[at + 2] = px[b];
						oxy[at + 3] = py[b];
						oxy[at + 4] = px[c];
						oxy[at + 5] = py[c];
						oxy[at + 6] = px[d];
						oxy[at + 7] = py[d];
						ouv[at] = colU[j];
						ouv[at + 1] = rowV[r];
						ouv[at + 2] = colU[j];
						ouv[at + 3] = rowV[r + 1];
						ouv[at + 4] = colU[j + 1];
						ouv[at + 5] = rowV[r + 1];
						ouv[at + 6] = colU[j + 1];
						ouv[at + 7] = rowV[r];
						q++;
					}
				}
				quads[k] = q;
			}
		}

		private void project(View v, double dx, double dy, double dz, int w, int h, int at) {
			double vx = dx * v.rx + dz * v.rz;
			double vy = dx * v.ux + dy * v.uy + dz * v.uz;
			double vz = dx * v.fx + dy * v.fy + dz * v.fz;
			double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
			if (vz < NEAR_COS * len) {
				on[at] = false;
				return;
			}
			on[at] = true;
			// Window pixels, edge based (pixel i spans i..i+1), as LiveRenderer's ray through a pixel's middle.
			px[at] = (float) ((vx / vz / v.tanX + 1) * w * 0.5);
			py[at] = (float) ((1 - vy / vz / v.tanY) * h * 0.5);
		}
	}

	// ------------------------------------------------------------------------------------------------ strips of a face

	/** Mesh rows a strip of a face holds: a face goes onto the GPU as {@link #STRIPS} strips, one a frame, so none stalls a frame. */
	static final int STRIP_ROWS = 6;
	public static final int STRIPS = ROWS / STRIP_ROWS;
	/** Rows of picture a strip carries past its mesh rows (the filter reads them at its seams, so the seams can't show). */
	static final int SEAM = 2;

	/** The texture row a mesh row's edge {@code r} (0..ROWS) of face size {@code n} sits on. */
	static double rowPixel(int n, int r) {
		return GUARD + faceHeight(n) * (double) r / ROWS;
	}

	/** The first texture row of strip {@code s} of a face of size {@code n}. */
	public static int stripTop(int n, int s) {
		return s == 0 ? 0 : Math.max(0, (int) Math.floor(rowPixel(n, s * STRIP_ROWS)) - SEAM);
	}

	/** The texture row after the last of strip {@code s} of a face of size {@code n}. */
	public static int stripBottom(int n, int s) {
		return s == STRIPS - 1 ? textureHeight(n) : Math.min(textureHeight(n), (int) Math.ceil(rowPixel(n, (s + 1) * STRIP_ROWS)) + SEAM);
	}

	/**
	 * A {@link Mesh}'s quads split by strip: {@code xy[k * STRIPS + s]}, {@code uv[...]} (v in the strip's own texture) and
	 * {@code quads[...]} for strip s of face k. Reused frame to frame; grown, never per frame.
	 */
	public static final class Strips {
		public final float[][] xy = new float[4 * STRIPS][];
		public final float[][] uv = new float[4 * STRIPS][];
		public final int[] quads = new int[4 * STRIPS];

		public Strips() {
			for (int i = 0; i < 4 * STRIPS; i++) {
				xy[i] = new float[COLUMNS * STRIP_ROWS * 8];
				uv[i] = new float[COLUMNS * STRIP_ROWS * 8];
			}
		}

		/** {@code m}'s quads (built for faces of size {@code n}) into their strips. */
		public void split(Mesh m, int n) {
			java.util.Arrays.fill(quads, 0);
			int th = textureHeight(n);
			double rowH = faceHeight(n) / (double) ROWS;
			for (int k = 0; k < 4; k++) {
				float[] sxy = m.xy[k];
				float[] suv = m.uv[k];
				for (int q = 0; q < m.quads[k]; q++) {
					int at = q * 8;
					int r = (int) Math.round((suv[at + 1] * th - GUARD) / rowH);
					int s = Math.max(0, Math.min(STRIPS - 1, r / STRIP_ROWS));
					int i = k * STRIPS + s;
					float top = stripTop(n, s);
					float span = stripBottom(n, s) - top;
					int to = quads[i]++ * 8;
					float[] dxy = xy[i];
					float[] duv = uv[i];
					System.arraycopy(sxy, at, dxy, to, 8);
					for (int c = 0; c < 8; c += 2) {
						duv[to + c] = suv[at + c];
						duv[to + c + 1] = (suv[at + c + 1] * th - top) / span;
					}
				}
			}
		}
	}

	// ------------------------------------------------------------------------------------------- the same view on the CPU

	/**
	 * The turned view drawn on the CPU from the four faces ({@code faces[k]}: ARGB, {@link #textureWidth} × {@link #textureHeight}
	 * of {@code n}), exactly the view the mesh approximates (bilinear, then the still's vignette): for the offline renders and
	 * the tests. Returns ARGB w × h.
	 */
	public static int[] renderCpu(int[][] faces, int n, double thetaDeg, int w, int h, float vignette) {
		int tw = textureWidth(n);
		int th = textureHeight(n);
		double vMax = faceHeight(n) / (double) n;
		LiveRenderer.Camera t = title();
		View v = new View().set(t.yaw + thetaDeg, t.pitch, t.fov, w, h);
		double[] fx = new double[4];
		double[] fz = new double[4];
		for (int k = 0; k < 4; k++) {
			double yaw = Math.toRadians(t.yaw + 90.0 * k);
			fx[k] = Math.sin(yaw);
			fz[k] = -Math.cos(yaw);
		}
		int[] out = new int[w * h];
		for (int y = 0; y < h; y++) {
			double sy = v.tanY * (1 - 2 * (y + 0.5) / h);
			double vy = (y + 0.5) / h * 2 - 1;
			for (int x = 0; x < w; x++) {
				double sx = v.tanX * (2 * (x + 0.5) / w - 1);
				double dx = v.fx + sx * v.rx + sy * v.ux;
				double dy = v.fy + sy * v.uy;
				double dz = v.fz + sx * v.rz + sy * v.uz;
				int best = 0;
				double bestDot = -2;
				for (int k = 0; k < 4; k++) {
					double d = dx * fx[k] + dz * fz[k];
					if (d > bestDot) {
						bestDot = d;
						best = k;
					}
				}
				// The face's right is its forward turned 90 degrees: (cos, sin) = (-fz, fx).
				double u = (dx * -fz[best] + dz * fx[best]) / bestDot;
				double vv = Math.max(-vMax, Math.min(vMax, dy / bestDot));
				double tx = GUARD + (u + 1) * n * 0.5 - 0.5;
				double ty = GUARD + (vMax - vv) * n * 0.5 - 0.5;
				int c = bilinear(faces[best], tw, th, tx, ty);
				double vx = (x + 0.5) / w * 2 - 1;
				out[y * w + x] = shade(c, vignetteShade(vx, vy, vignette));
			}
		}
		return out;
	}

	private static int bilinear(int[] px, int w, int h, double x, double y) {
		int x0 = (int) Math.floor(x);
		int y0 = (int) Math.floor(y);
		double ax = x - x0;
		double ay = y - y0;
		int xa = Math.max(0, Math.min(w - 1, x0));
		int xb = Math.max(0, Math.min(w - 1, x0 + 1));
		int ya = Math.max(0, Math.min(h - 1, y0));
		int yb = Math.max(0, Math.min(h - 1, y0 + 1));
		int p00 = px[ya * w + xa];
		int p10 = px[ya * w + xb];
		int p01 = px[yb * w + xa];
		int p11 = px[yb * w + xb];
		int out = 0xFF000000;
		for (int s = 0; s <= 16; s += 8) {
			double top = ((p00 >> s) & 255) * (1 - ax) + ((p10 >> s) & 255) * ax;
			double bot = ((p01 >> s) & 255) * (1 - ax) + ((p11 >> s) & 255) * ax;
			out |= ((int) Math.round(top * (1 - ay) + bot * ay) & 255) << s;
		}
		return out;
	}

	private static int shade(int c, double s) {
		int r = (int) Math.round(((c >> 16) & 255) * s);
		int g = (int) Math.round(((c >> 8) & 255) * s);
		int b = (int) Math.round((c & 255) * s);
		return 0xFF000000 | r << 16 | g << 8 | b;
	}

	/** The still's lens falloff at (vx, vy) in -1..1 of the frame (LiveRenderer's grade): 1 in the middle, a little less out. */
	public static double vignetteShade(double vx, double vy, float vignette) {
		double d = (vx * vx * 0.75 + vy * vy) * 0.5;
		return 1 - vignette * d * d * 1.6 - vignette * d * 0.35;
	}

	/**
	 * The lens falloff as a {@code size × size} ARGB texture of black whose opacity darkens exactly as the still's grade does:
	 * stretched over the window (its coordinates are the frame's, whatever its shape) over the faces, which are drawn without it.
	 */
	public static int[] vignetteTexture(int size, float vignette) {
		int[] out = new int[size * size];
		for (int y = 0; y < size; y++) {
			double vy = (y + 0.5) / size * 2 - 1;
			for (int x = 0; x < size; x++) {
				double vx = (x + 0.5) / size * 2 - 1;
				int a = (int) Math.round(255 * (1 - vignetteShade(vx, vy, vignette)));
				out[y * size + x] = Math.max(0, Math.min(255, a)) << 24;
			}
		}
		return out;
	}
}

package com.flintclient.client.backdrop.live;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Draws the live scene from a camera into ARGB pixels on the CPU, the same on every Minecraft version: every quad is a plane,
 * so each pixel's place on it (and its texture, its baked light) comes from one division, exactly in perspective. Rows are
 * split into bands drawn in parallel, nearest quads first so hidden pixels cost only a depth test. Then the lake's
 * reflection, the sky and its stars, light atmospheric perspective, and a light lens falloff (no bloom, blur or haze). A
 * still frame is drawn larger and averaged down (anti-aliased); a frame in motion is drawn smaller and scaled up. Not thread
 * safe: one frame at a time.
 */
public final class LiveRenderer {
	/** The camera: where it is, which way it looks (yaw 0 looks toward -z, + turns right; pitch + looks up), its vertical FOV. */
	public static final class Camera {
		public float x;
		public float y;
		public float z;
		public float yaw;
		public float pitch;
		public float fov;
		/** The distance the view is about (a note for the shots: the picture is sharp throughout, nothing blurs). */
		public float focus;
		/** Exposure for this view, times the picture's own (a close, lamp-lit view a little less, as a camera would): 1 by default. */
		public float ev = 1;

		public Camera set(float x, float y, float z, float yaw, float pitch, float fov, float focus) {
			this.x = x;
			this.y = y;
			this.z = z;
			this.yaw = yaw;
			this.pitch = pitch;
			this.fov = fov;
			this.focus = focus;
			return this;
		}

		public Camera copy() {
			Camera c = new Camera().set(x, y, z, yaw, pitch, fov, focus);
			c.ev = ev;
			return c;
		}
	}

	private static final float NEAR = 0.05F;
	private static final float EDGE = 0.002F;
	private static final int BAND = 16;
	/** Per visible quad: A B C K S1x S1y S1c s0 T1x T1y T1c t0 fog fogR fogG fogB tintR tintG tintB. */
	private static final int QS = 19;

	private final LiveScene scene;
	private final LiveMesh mesh;
	private final LiveTextures textures;
	private final LiveSky sky;
	private final ExecutorService pool;
	private final int threads;

	/** Exposure before the tone curve (the sky's colours are written for this one). */
	static final float EXPOSURE = 1.45F;
	public float exposure = EXPOSURE;
	public float vignette = 0.12F;
	/**
	 * The reflection picture's height when set (above 0): a pano face, wider in angle than a still, gets the reflection density
	 * of the still it continues ({@link LivePano#reflectionHeight}); 0: half the internal height, as always.
	 */
	public int reflectionHeight;
	/** The cloud deck's strength in the lake's mirrored view: half, so its reflection is a soft tint, never pale panels. */
	static final float MIRRORED_DECK = 0.5F;
	/** The stars' size against the picture's height (a pano face: the still's angular size, {@link LivePano#starScale}). */
	public float starScale = 1;
	/**
	 * Set from any thread to stop the picture being drawn (a world or a server is being joined): it stops at its next band
	 * and render() throws a CancellationException. The caller clears it before drawing again.
	 */
	public volatile boolean stop;

	private static final int STARS = 3400;
	private final float[] stars;
	private final float[] ripple;

	// Per frame (reused).
	private float[] qs = new float[0];
	private int[] qi = new int[0];
	private int[] order = new int[0];
	private float[] qdepth = new float[0];
	private int[] bandStart = new int[0];
	private int[] bandItems = new int[0];

	public LiveRenderer(LiveScene scene, LiveMesh mesh, LiveTextures textures, LiveSky sky, ExecutorService pool, int threads) {
		this.scene = scene;
		this.mesh = mesh;
		this.textures = textures;
		this.sky = sky;
		this.pool = pool;
		this.threads = threads;
		Random r = new Random(0x5EED_F11L);
		stars = new float[STARS * 4];
		for (int k = 0; k < STARS; k++) {
			double zc = r.nextDouble() * 0.96 + 0.04;
			double phi = r.nextDouble() * Math.PI * 2;
			double rad = Math.sqrt(1 - zc * zc);
			stars[k * 4] = (float) (rad * Math.cos(phi));
			stars[k * 4 + 1] = (float) zc;
			stars[k * 4 + 2] = (float) (rad * Math.sin(phi));
			double b = r.nextDouble();
			stars[k * 4 + 3] = (float) (0.18 + 0.82 * b * b * b * b);
		}
		ripple = new float[64 * 64 * 2];
		Random n = new Random(77);
		float[] base = new float[16 * 16 * 2];
		for (int k = 0; k < base.length; k++) {
			base[k] = n.nextFloat() * 2 - 1;
		}
		for (int y = 0; y < 64; y++) {
			for (int x = 0; x < 64; x++) {
				for (int c = 0; c < 2; c++) {
					float fx = x / 4.0F;
					float fy = y / 4.0F;
					int x0 = (int) fx;
					int y0 = (int) fy;
					float tx = fx - x0;
					float ty = fy - y0;
					tx = tx * tx * (3 - 2 * tx);
					ty = ty * ty * (3 - 2 * ty);
					float a = base[((y0 & 15) * 16 + (x0 & 15)) * 2 + c];
					float b = base[((y0 & 15) * 16 + ((x0 + 1) & 15)) * 2 + c];
					float cc = base[(((y0 + 1) & 15) * 16 + (x0 & 15)) * 2 + c];
					float d = base[(((y0 + 1) & 15) * 16 + ((x0 + 1) & 15)) * 2 + c];
					ripple[(y * 64 + x) * 2 + c] = a + (b - a) * tx + (cc - a) * ty + (a - b - cc + d) * tx * ty;
				}
			}
		}
	}

	/** One view's setup: the camera basis and the pixel-to-direction map. */
	private static final class View {
		float cx;
		float cy;
		float cz;
		float rx;
		float ry;
		float rz;
		float ux;
		float uy;
		float uz;
		float fx;
		float fy;
		float fz;
		float ax;
		float bx;
		float ay;
		float by;
		float tanX;
		float tanY;
		int w;
		int h;
		boolean mirror;
		float clipY;

		static View of(Camera c, int w, int h) {
			View v = new View();
			double yaw = Math.toRadians(c.yaw);
			double pitch = Math.toRadians(c.pitch);
			v.cx = c.x;
			v.cy = c.y;
			v.cz = c.z;
			v.fx = (float) (Math.sin(yaw) * Math.cos(pitch));
			v.fy = (float) Math.sin(pitch);
			v.fz = (float) (-Math.cos(yaw) * Math.cos(pitch));
			v.rx = (float) Math.cos(yaw);
			v.ry = 0;
			v.rz = (float) Math.sin(yaw);
			// up = right × forward
			v.ux = v.ry * v.fz - v.rz * v.fy;
			v.uy = v.rz * v.fx - v.rx * v.fz;
			v.uz = v.rx * v.fy - v.ry * v.fx;
			v.w = w;
			v.h = h;
			v.tanY = (float) Math.tan(Math.toRadians(c.fov) / 2);
			v.tanX = v.tanY * w / h;
			v.ax = 2 * v.tanX / w;
			v.bx = v.tanX * (1.0F / w - 1);
			v.ay = -2 * v.tanY / h;
			v.by = v.tanY * (1 - 1.0F / h);
			return v;
		}

		/** This view mirrored in the plane y = {@code waterY} (the lake's reflection): same pixels, reflected world. */
		View mirrored(float waterY) {
			View m = new View();
			m.cx = cx;
			m.cy = 2 * waterY - cy;
			m.cz = cz;
			m.rx = rx;
			m.ry = -ry;
			m.rz = rz;
			m.ux = ux;
			m.uy = -uy;
			m.uz = uz;
			m.fx = fx;
			m.fy = -fy;
			m.fz = fz;
			m.w = w;
			m.h = h;
			m.tanX = tanX;
			m.tanY = tanY;
			m.ax = ax;
			m.bx = bx;
			m.ay = ay;
			m.by = by;
			m.mirror = true;
			m.clipY = waterY - 0.02F;
			return m;
		}

		View scaled(int nw, int nh) {
			View m = mirror ? this : this;
			View s = new View();
			s.cx = m.cx;
			s.cy = m.cy;
			s.cz = m.cz;
			s.rx = m.rx;
			s.ry = m.ry;
			s.rz = m.rz;
			s.ux = m.ux;
			s.uy = m.uy;
			s.uz = m.uz;
			s.fx = m.fx;
			s.fy = m.fy;
			s.fz = m.fz;
			s.w = nw;
			s.h = nh;
			s.tanX = m.tanX;
			s.tanY = m.tanY;
			s.ax = 2 * s.tanX / nw;
			s.bx = s.tanX * (1.0F / nw - 1);
			s.ay = -2 * s.tanY / nh;
			s.by = s.tanY * (1 - 1.0F / nh);
			s.mirror = m.mirror;
			s.clipY = m.clipY;
			return s;
		}
	}

	/** Buffers of one target size, reused while the size stays. */
	private static final class Target {
		final int w;
		final int h;
		final int[] colour;
		final float[] depth;

		Target(int w, int h) {
			this.w = w;
			this.h = h;
			this.colour = new int[w * h];
			this.depth = new float[w * h];
		}
	}

	private Target main;
	private Target reflection;
	/** This frame is part of a move (drawn smaller): no far blur, a coarser reflection. */
	private boolean moving;

	/**
	 * Draws {@code camera}'s view, {@code outW × outH} pixels into {@code out} (ARGB; made when null or the wrong size): at
	 * {@code scale} × that size inside (above 1: anti-aliased by averaging; below 1: the caller shows it scaled up, and
	 * {@code out} is then the smaller size, see {@link #size}).
	 */
	public int[] render(Camera camera, int outW, int outH, float scale, int[] out) throws Exception {
		if (scale > 1F && scale <= 1.001F) {
			// Next to 1 (a 3840 × 2160 window's still scale is 1.0003): drawn at exactly the size asked. Rounded up instead it
			// was 3841 × 2161 and, not averaged down, came back one pixel a row wider than the caller reads it: a sheared picture.
			scale = 1F;
		}
		int w = Math.max(16, Math.round(outW * scale));
		int h = Math.max(16, Math.round(outH * scale));
		moving = scale < 1;
		int rw = Math.max(8, moving ? w / 3 : w / 2);
		int rh = Math.max(8, moving ? h / 3 : h / 2);
		if (reflectionHeight > 0 && !moving) {
			rh = reflectionHeight;
			rw = Math.max(8, Math.round(rh * (float) w / h));
		}
		if (main == null || main.w != w || main.h != h) {
			main = new Target(w, h);
		}
		if (reflection == null || reflection.w != rw || reflection.h != rh) {
			reflection = new Target(rw, rh);
		}
		exposure = EXPOSURE * camera.ev;
		View view = View.of(camera, w, h);
		boolean water = !Float.isNaN(scene.waterY) && camera.y > scene.waterY;
		// The moon goes on last, texel-sharp, in the picture only (the game's water doesn't mirror it).
		boolean moonAfter = sky.moonTexels() != null;
		if (water) {
			sky.moonInSky = !moonAfter;
			View mv = view.mirrored(scene.waterY).scaled(reflection.w, reflection.h);
			draw(mv, reflection, null);
			blurReflection(reflection);
		}
		sky.moonInSky = !moonAfter;
		draw(view, main, water ? reflection : null);
		sky.moonInSky = true;
		long p0 = System.nanoTime();
		post(main, camera, view);
		tPost += System.nanoTime() - p0;
		if (scale > 1.001F) {
			if (out == null || out.length != outW * outH) {
				out = new int[outW * outH];
			}
			downsample(main, out, outW, outH);
		} else {
			if (out == null || out.length != w * h) {
				out = new int[w * h];
			}
			for (int k = 0; k < w * h; k++) {
				out[k] = 0xFF000000 | main.colour[k];
			}
		}
		if (moonAfter) {
			int ow = scale > 1.001F ? outW : w;
			drawMoon(view, out, ow, out.length / ow);
		}
		return out;
	}

	/**
	 * The game's moon over the finished picture where the sky shows: its own texels one to one, nearest, square to the screen
	 * (as the game draws it), about 20 pixels tall at 540 (40 at 1080: small and crisp) and in whole pixels per texel. No blur, bloom or haze on it.
	 */
	private void drawMoon(View v, int[] out, int ow, int oh) {
		int[] mt = sky.moonTexels();
		int n = sky.moonSide();
		if (mt == null || n <= 0 || sky.clouds || !sky.moonShown) {
			return;
		}
		float[] d = sky.moonDisc;
		float vx = d[0] * v.rx + d[1] * v.ry + d[2] * v.rz;
		float vy = d[0] * v.ux + d[1] * v.uy + d[2] * v.uz;
		float vz = d[0] * v.fx + d[1] * v.fy + d[2] * v.fz;
		if (vz <= 0.05F) {
			return;
		}
		int w = main.w;
		int h = main.h;
		float cx = (vx / vz - v.bx) / v.ax * ow / w;
		float cy = (vy / vz - v.by) / v.ay * oh / h;
		int texel = Math.max(1, Math.round(oh * 20.0F / 540.0F / n));
		int side = texel * n;
		int x0 = Math.round(cx - side * 0.5F);
		int y0 = Math.round(cy - side * 0.5F);
		float[] depth = main.depth;
		for (int y = Math.max(0, y0); y < Math.min(oh, y0 + side); y++) {
			int ty = (y - y0) / texel;
			int my = Math.min(h - 1, (int) ((y + 0.5F) * h / oh));
			for (int x = Math.max(0, x0); x < Math.min(ow, x0 + side); x++) {
				int mx = Math.min(w - 1, (int) ((x + 0.5F) * w / ow));
				if (depth[my * w + mx] != Float.POSITIVE_INFINITY) {
					continue;
				}
				int c = mt[ty * n + (x - x0) / texel];
				int a = c >>> 24;
				int top = Math.max((c >> 16) & 255, Math.max((c >> 8) & 255, c & 255));
				// Only the moon's own texels (the tile's faint wash round it is left out).
				if (top * a / 255 < 50) {
					continue;
				}
				int bg = out[y * ow + x];
				int r = (((c >> 16) & 255) * a + ((bg >> 16) & 255) * (255 - a)) / 255;
				int g = (((c >> 8) & 255) * a + ((bg >> 8) & 255) * (255 - a)) / 255;
				int b = ((c & 255) * a + (bg & 255) * (255 - a)) / 255;
				out[y * ow + x] = 0xFF000000 | r << 16 | g << 8 | b;
			}
		}
	}

	/**
	 * Where world point (x, y, z) lands in {@code camera}'s w × h picture: {@code out} gets its pixel x and y and how many pixels
	 * a block measures at its distance. False when it is behind the camera. Pure (the menu's small live touches use it).
	 */
	public static boolean project(Camera camera, int w, int h, float x, float y, float z, float[] out) {
		View v = View.of(camera, w, h);
		float dx = x - v.cx;
		float dy = y - v.cy;
		float dz = z - v.cz;
		float vx = dx * v.rx + dy * v.ry + dz * v.rz;
		float vy = dx * v.ux + dy * v.uy + dz * v.uz;
		float vz = dx * v.fx + dy * v.fy + dz * v.fz;
		if (vz <= NEAR) {
			return false;
		}
		out[0] = (vx / vz - v.bx) / v.ax;
		out[1] = (vy / vz - v.by) / v.ay;
		out[2] = h / (2 * v.tanY * vz);
		return true;
	}

	/** The pixel size {@link #render} makes for a scale at or below 1. */
	public static int[] size(int outW, int outH, float scale) {
		return new int[] {Math.max(16, Math.round(outW * scale)), Math.max(16, Math.round(outH * scale))};
	}

	// ---------------------------------------------------------------------------------------------------------------- draw

	public static long tSetup;
	public static long tSort;
	public static long tRaster;
	public static long tPost;
	public static long visibleCount;
	/** Tools only: when set (main target's size), the quad drawn at each pixel. */
	public static int[] debugQuad;

	private void draw(View v, Target t, Target refl) throws Exception {
		long c0 = System.nanoTime();
		int n = mesh.count;
		if (qs.length < n * QS) {
			qs = new float[n * QS];
			qi = new int[n * 6];
			qdepth = new float[n];
			order = new int[n];
		}
		// Set up every quad (parallel).
		AtomicInteger next = new AtomicInteger();
		run(() -> {
			float[] scratch = new float[16];
			int q;
			while (!stop && (q = next.getAndAdd(256)) < n) {
				int end = Math.min(n, q + 256);
				for (int k = q; k < end; k++) {
					setup(v, k, scratch);
				}
			}
		});
		long c1 = System.nanoTime();
		tSetup += c1 - c0;
		// Nearest first: a bucket sort by distance.
		int visible = 0;
		int[] counts = new int[512];
		for (int k = 0; k < n; k++) {
			if (qi[k * 6] >= 0) {
				counts[bucket(qdepth[k])]++;
				visible++;
			}
		}
		int[] starts = new int[513];
		for (int b = 0; b < 512; b++) {
			starts[b + 1] = starts[b] + counts[b];
		}
		int[] fill = Arrays.copyOf(starts, 512);
		for (int k = 0; k < n; k++) {
			if (qi[k * 6] >= 0) {
				order[fill[bucket(qdepth[k])]++] = k;
			}
		}
		// Bin into bands of rows.
		int bands = (t.h + BAND - 1) / BAND;
		if (bandStart.length < bands + 1) {
			bandStart = new int[bands + 1];
		}
		int[] bandCount = new int[bands];
		for (int o = 0; o < visible; o++) {
			int k = order[o];
			int y0 = qi[k * 6 + 2] / BAND;
			int y1 = qi[k * 6 + 3] / BAND;
			for (int b = y0; b <= y1; b++) {
				bandCount[b]++;
			}
		}
		bandStart[0] = 0;
		for (int b = 0; b < bands; b++) {
			bandStart[b + 1] = bandStart[b] + bandCount[b];
		}
		if (bandItems.length < bandStart[bands]) {
			bandItems = new int[bandStart[bands] + 1024];
		}
		int[] bf = Arrays.copyOf(bandStart, bands);
		for (int o = 0; o < visible; o++) {
			int k = order[o];
			int y0 = qi[k * 6 + 2] / BAND;
			int y1 = qi[k * 6 + 3] / BAND;
			for (int b = y0; b <= y1; b++) {
				bandItems[bf[b]++] = k;
			}
		}
		long c2 = System.nanoTime();
		tSort += c2 - c1;
		visibleCount += visible;
		Arrays.fill(t.depth, Float.POSITIVE_INFINITY);
		AtomicInteger nextBand = new AtomicInteger();
		run(() -> {
			float[] sc = new float[3];
			int b;
			while (!stop && (b = nextBand.getAndIncrement()) < bands) {
				band(v, t, refl, b, sc);
			}
		});
		tRaster += System.nanoTime() - c2;
	}

	private static int bucket(float d) {
		int b = (int) (d * 2.5F);
		return b < 0 ? 0 : b > 511 ? 511 : b;
	}

	/** Projects quad {@code k}: its bounding box on screen and the plane's per-pixel equations; qi[k*6] = -1 if not drawn. */
	private void setup(View v, int k, float[] scratch) {
		float[] f = mesh.f;
		int p = k * LiveMesh.F;
		int flags = mesh.i[k * LiveMesh.I + 2];
		int o = k * 6;
		if (v.mirror && (flags & LiveMesh.WATER) != 0) {
			qi[o] = -1;
			return;
		}
		float ox = f[p] - v.cx;
		float oy = f[p + 1] - v.cy;
		float oz = f[p + 2] - v.cz;
		float e1x = f[p + 3];
		float e1y = f[p + 4];
		float e1z = f[p + 5];
		float e2x = f[p + 6];
		float e2y = f[p + 7];
		float e2z = f[p + 8];
		if (v.mirror) {
			// Only what's above the water shows in it.
			float top = Math.max(Math.max(f[p + 1], f[p + 1] + e1y), Math.max(f[p + 1] + e2y, f[p + 1] + e1y + e2y));
			if (top < v.clipY) {
				qi[o] = -1;
				return;
			}
		}
		float nx = f[p + 9];
		float ny = f[p + 10];
		float nz = f[p + 11];
		float facing = nx * ox + ny * oy + nz * oz;
		if (facing >= 0) {
			if ((flags & LiveMesh.DOUBLE) == 0) {
				qi[o] = -1;
				return;
			}
		}
		// View space.
		float Ox = ox * v.rx + oy * v.ry + oz * v.rz;
		float Oy = ox * v.ux + oy * v.uy + oz * v.uz;
		float Oz = ox * v.fx + oy * v.fy + oz * v.fz;
		float E1x = e1x * v.rx + e1y * v.ry + e1z * v.rz;
		float E1y = e1x * v.ux + e1y * v.uy + e1z * v.uz;
		float E1z = e1x * v.fx + e1y * v.fy + e1z * v.fz;
		float E2x = e2x * v.rx + e2y * v.ry + e2z * v.rz;
		float E2y = e2x * v.ux + e2y * v.uy + e2z * v.uz;
		float E2z = e2x * v.fx + e2y * v.fy + e2z * v.fz;
		// Corners: bounding box, and culling against the view.
		float minX = Float.MAX_VALUE;
		float minY = Float.MAX_VALUE;
		float maxX = -Float.MAX_VALUE;
		float maxY = -Float.MAX_VALUE;
		boolean behind = false;
		int inFront = 0;
		int left = 0;
		int right = 0;
		int above = 0;
		int below = 0;
		// The corners in order round the quad, clipped to the near plane (a quad crossing it keeps only its part in front).
		float[] sc = scratch;
		for (int c = 0; c < 4; c++) {
			float s = c == 1 || c == 2 ? 1 : 0;
			float tt = c >= 2 ? 1 : 0;
			sc[c] = Ox + s * E1x + tt * E2x;
			sc[4 + c] = Oy + s * E1y + tt * E2y;
			sc[8 + c] = Oz + s * E1z + tt * E2z;
		}
		for (int c = 0; c < 4; c++) {
			int d = (c + 1) & 3;
			for (int pass = 0; pass < 2; pass++) {
				float x;
				float y;
				float z;
				if (pass == 0) {
					if (sc[8 + c] <= NEAR) {
						behind = true;
						continue;
					}
					x = sc[c];
					y = sc[4 + c];
					z = sc[8 + c];
					inFront++;
				} else {
					// Where the edge c..d crosses the near plane.
					if ((sc[8 + c] > NEAR) == (sc[8 + d] > NEAR)) {
						continue;
					}
					float kk = (NEAR + 1e-4F - sc[8 + c]) / (sc[8 + d] - sc[8 + c]);
					x = sc[c] + (sc[d] - sc[c]) * kk;
					y = sc[4 + c] + (sc[4 + d] - sc[4 + c]) * kk;
					z = NEAR + 1e-4F;
				}
				float rxz = x / z;
				float ryz = y / z;
				if (pass == 0) {
					if (rxz < -v.tanX) {
						left++;
					}
					if (rxz > v.tanX) {
						right++;
					}
					if (ryz > v.tanY) {
						above++;
					}
					if (ryz < -v.tanY) {
						below++;
					}
				}
				float px = (rxz - v.bx) / v.ax;
				float py = (ryz - v.by) / v.ay;
				minX = Math.min(minX, px);
				maxX = Math.max(maxX, px);
				minY = Math.min(minY, py);
				maxY = Math.max(maxY, py);
			}
		}
		if (inFront == 0 || (!behind && (left == 4 || right == 4 || above == 4 || below == 4))) {
			qi[o] = -1;
			return;
		}
		int x0;
		int x1;
		int y0;
		int y1;
		x0 = Math.max(0, (int) Math.floor(Math.max(-1e6F, minX)) - 1);
		y0 = Math.max(0, (int) Math.floor(Math.max(-1e6F, minY)) - 1);
		x1 = Math.min(v.w - 1, (int) Math.ceil(Math.min(1e6F, maxX)) + 1);
		y1 = Math.min(v.h - 1, (int) Math.ceil(Math.min(1e6F, maxY)) + 1);
		if (x0 > x1 || y0 > y1) {
			qi[o] = -1;
			return;
		}
		// The plane: n · d (linear in the pixel) and K, with z = K / (n · d).
		float Nx = nx * v.rx + ny * v.ry + nz * v.rz;
		float Ny = nx * v.ux + ny * v.uy + nz * v.uz;
		float Nz = nx * v.fx + ny * v.fy + nz * v.fz;
		float K = Nx * Ox + Ny * Oy + Nz * Oz;
		// The dual basis: s = (P - O) · F1, t = (P - O) · F2.
		float g11 = E1x * E1x + E1y * E1y + E1z * E1z;
		float g12 = E1x * E2x + E1y * E2y + E1z * E2z;
		float g22 = E2x * E2x + E2y * E2y + E2z * E2z;
		float det = g11 * g22 - g12 * g12;
		if (Math.abs(det) < 1e-12F) {
			qi[o] = -1;
			return;
		}
		float F1x = (g22 * E1x - g12 * E2x) / det;
		float F1y = (g22 * E1y - g12 * E2y) / det;
		float F1z = (g22 * E1z - g12 * E2z) / det;
		float F2x = (g11 * E2x - g12 * E1x) / det;
		float F2y = (g11 * E2y - g12 * E1y) / det;
		float F2z = (g11 * E2z - g12 * E1z) / det;
		int b = k * QS;
		qs[b] = Nx * v.ax;
		qs[b + 1] = Ny * v.ay;
		qs[b + 2] = Nx * v.bx + Ny * v.by + Nz;
		qs[b + 3] = K;
		qs[b + 4] = F1x * v.ax;
		qs[b + 5] = F1y * v.ay;
		qs[b + 6] = F1x * v.bx + F1y * v.by + F1z;
		qs[b + 7] = F1x * Ox + F1y * Oy + F1z * Oz;
		qs[b + 8] = F2x * v.ax;
		qs[b + 9] = F2y * v.ay;
		qs[b + 10] = F2x * v.bx + F2y * v.by + F2z;
		qs[b + 11] = F2x * Ox + F2y * Oy + F2z * Oz;
		// Distance, fog and mist toward the quad's centre.
		float mx = Ox + 0.5F * (E1x + E2x);
		float my = Oy + 0.5F * (E1y + E2y);
		float mz = Oz + 0.5F * (E1z + E2z);
		float dist = (float) Math.sqrt(mx * mx + my * my + mz * mz);
		qdepth[k] = Math.max(0, mz);
		float wy = f[p + 1] + 0.5F * (e1y + e2y);
		float fog = 1 - (float) Math.exp(-dist * sky.fogDensity);
		if (!Float.isNaN(scene.waterY)) {
			float low = (float) Math.exp(-Math.max(0, wy - scene.waterY) / 3.5F);
			fog += sky.mist * low * (1 - (float) Math.exp(-dist * 0.012F));
		}
		fog = Math.min(0.97F, fog);
		float[] fc = sc;
		float wx = (f[p] + 0.5F * (e1x + e2x)) - v.cx;
		float wz = (f[p + 2] + 0.5F * (e1z + e2z)) - v.cz;
		sky.fog(wx, wz, fc);
		qs[b + 12] = fog;
		qs[b + 13] = tone(fc[0] * exposure);
		qs[b + 14] = tone(fc[1] * exposure);
		qs[b + 15] = tone(fc[2] * exposure);
		int tint = mesh.i[k * LiveMesh.I + 1];
		qs[b + 16] = ((tint >> 16) & 255) / 255.0F * exposure / 255.0F;
		qs[b + 17] = ((tint >> 8) & 255) / 255.0F * exposure / 255.0F;
		qs[b + 18] = (tint & 255) / 255.0F * exposure / 255.0F;
		// Mip level from how many texels fall in a pixel (more at a glancing angle).
		float cos = Math.abs(Nx * mx + Ny * my + Nz * mz) / Math.max(1e-4F, dist);
		float texelsPerPixel = dist * (2 * v.tanY / v.h) * textures.width(mesh.i[k * LiveMesh.I]) / Math.max(0.3F, cos);
		int mip = 0;
		while (texelsPerPixel > 1.9F && mip < 4) {
			texelsPerPixel *= 0.5F;
			mip++;
		}
		qi[o] = k;
		qi[o + 1] = mip;
		qi[o + 2] = y0;
		qi[o + 3] = y1;
		qi[o + 4] = x0;
		qi[o + 5] = x1;
	}

	/** The rows of band {@code b}. */
	private void band(View v, Target t, Target refl, int b, float[] sc) {
		int rowStart = b * BAND;
		int rowEnd = Math.min(t.h, rowStart + BAND);
		int w = t.w;
		int[] colour = t.colour;
		float[] depth = t.depth;
		float[] mf = mesh.f;
		int[] mi = mesh.i;
		float[] light = mesh.light;
		for (int it = bandStart[b]; it < bandStart[b + 1]; it++) {
			int k = bandItems[it];
			int o = k * 6;
			int mip = qi[o + 1];
			int y0 = Math.max(rowStart, qi[o + 2]);
			int y1 = Math.min(rowEnd - 1, qi[o + 3]);
			int x0 = qi[o + 4];
			int x1 = qi[o + 5];
			int s = k * QS;
			float A = qs[s];
			float B = qs[s + 1];
			float C = qs[s + 2];
			float K = qs[s + 3];
			float S1x = qs[s + 4];
			float S1y = qs[s + 5];
			float S1c = qs[s + 6];
			float s0 = qs[s + 7];
			float T1x = qs[s + 8];
			float T1y = qs[s + 9];
			float T1c = qs[s + 10];
			float t0 = qs[s + 11];
			float fog = qs[s + 12];
			float keep = 1 - fog;
			float fogR = qs[s + 13] * fog;
			float fogG = qs[s + 14] * fog;
			float fogB = qs[s + 15] * fog;
			float tr = qs[s + 16];
			float tg = qs[s + 17];
			float tb = qs[s + 18];
			int p = k * LiveMesh.F;
			float U0 = mf[p + 12];
			float Us = mf[p + 13];
			float Ut = mf[p + 14];
			float V0 = mf[p + 15];
			float Vs = mf[p + 16];
			float Vt = mf[p + 17];
			int tex = mi[k * LiveMesh.I];
			int flags = mi[k * LiveMesh.I + 2];
			int lmOff = mi[k * LiveMesh.I + 3];
			int lmS = mi[k * LiveMesh.I + 4];
			int lmT = mi[k * LiveMesh.I + 5];
			boolean repeat = (flags & LiveMesh.REPEAT) != 0;
			int[][] lv = textures.levels.get(tex);
			if (mip >= lv.length) {
				mip = lv.length - 1;
			}
			int[] texels = lv[mip];
			int tw = Math.max(1, textures.width(tex) >> mip);
			int th = Math.max(1, textures.height(tex) >> mip);
			float mipScale = 1.0F / (1 << mip);
			boolean cutout = (flags & LiveMesh.CUTOUT) != 0;
			boolean isWater = (flags & LiveMesh.WATER) != 0;
			// A light's own block (a lantern, the fire, a torch) draws at full light.
			boolean emissive = (flags & LiveMesh.EMISSIVE) != 0;
			float unexpose = 1 / exposure;
			boolean clip = v.mirror;
			int[] dq = t == main ? debugQuad : null;
			for (int y = y0; y <= y1; y++) {
				float ndRow = B * y + C;
				float sRow = S1y * y + S1c;
				float tRow = T1y * y + T1c;
				int row = y * w;
				float clipRow = clip ? (v.uy * (v.ay * y + v.by) + v.fy) : 0;
				for (int x = x0; x <= x1; x++) {
					float nd = A * x + ndRow;
					float z = K / nd;
					if (!(z > NEAR) || z >= depth[row + x]) {
						continue;
					}
					float ss = z * (S1x * x + sRow) - s0;
					if (ss < -EDGE || ss > 1 + EDGE) {
						continue;
					}
					float tt = z * (T1x * x + tRow) - t0;
					if (tt < -EDGE || tt > 1 + EDGE) {
						continue;
					}
					if (clip) {
						float dirY = v.uy * 0 + clipRow;
						if (v.cy + z * dirY < v.clipY) {
							continue;
						}
					}
					ss = ss < 0 ? 0 : ss > 1 ? 1 : ss;
					tt = tt < 0 ? 0 : tt > 1 ? 1 : tt;
					int tx = (int) ((U0 + ss * Us + tt * Ut) * mipScale);
					int ty = (int) ((V0 + ss * Vs + tt * Vt) * mipScale);
					if (repeat) {
						tx = tx < 0 ? 0 : tx % tw;
						ty = ty < 0 ? 0 : ty % th;
					} else {
						tx = tx < 0 ? 0 : tx >= tw ? tw - 1 : tx;
						ty = ty < 0 ? 0 : ty >= th ? th - 1 : ty;
					}
					int texel = texels[ty * tw + tx];
					if (cutout && (texel >>> 24) < 110) {
						continue;
					}
					// Baked light, bilinear.
					float lr;
					float lg;
					float lb;
					if (lmS == 1 && lmT == 1) {
						lr = light[lmOff];
						lg = light[lmOff + 1];
						lb = light[lmOff + 2];
					} else {
						float fs = ss * lmS - 0.5F;
						float ft = tt * lmT - 0.5F;
						if (fs < 0) {
							fs = 0;
						}
						if (ft < 0) {
							ft = 0;
						}
						int ia = (int) fs;
						int ib = (int) ft;
						if (ia > lmS - 2) {
							ia = Math.max(0, lmS - 2);
						}
						if (ib > lmT - 2) {
							ib = Math.max(0, lmT - 2);
						}
						float fa = lmS == 1 ? 0 : Math.min(1, fs - ia);
						float fb = lmT == 1 ? 0 : Math.min(1, ft - ib);
						int i00 = lmOff + (ib * lmS + ia) * 3;
						int i10 = lmS == 1 ? i00 : i00 + 3;
						int i01 = lmT == 1 ? i00 : i00 + lmS * 3;
						int i11 = lmS == 1 ? i01 : i01 + 3;
						float w00 = (1 - fa) * (1 - fb);
						float w10 = fa * (1 - fb);
						float w01 = (1 - fa) * fb;
						float w11 = fa * fb;
						lr = light[i00] * w00 + light[i10] * w10 + light[i01] * w01 + light[i11] * w11;
						lg = light[i00 + 1] * w00 + light[i10 + 1] * w10 + light[i01 + 1] * w01 + light[i11 + 1] * w11;
						lb = light[i00 + 2] * w00 + light[i10 + 2] * w10 + light[i01 + 2] * w01 + light[i11 + 2] * w11;
					}
					float cr;
					float cg;
					float cb;
					float glowK = 0;
					if (isWater) {
						cr = toneFast(((texel >> 16) & 255) * tr * lr * 0.55F + 0.002F);
						cg = toneFast(((texel >> 8) & 255) * tg * lg * 0.55F + 0.009F);
						cb = toneFast((texel & 255) * tb * lb * 0.55F + 0.026F);
						// The lake's own body greyed toward slate: dusk water, not a navy sheet.
						float wl = cr * 0.3F + cg * 0.59F + cb * 0.11F;
						cr = (wl + (cr - wl) * 0.5F) * 1.3F;
						cg = (wl + (cg - wl) * 0.5F) * 1.3F;
						cb = (wl + (cb - wl) * 0.5F) * 1.3F;
						if (refl != null) {
							// The view direction's slope sets how much is mirrored (Fresnel), the ripples shift where.
							float dvx = v.ax * x + v.bx;
							float dvy = v.ay * y + v.by;
							float wdx = v.rx * dvx + v.ux * dvy + v.fx;
							float wdy = v.ry * dvx + v.uy * dvy + v.fy;
							float wdz = v.rz * dvx + v.uz * dvy + v.fz;
							float len = (float) Math.sqrt(wdx * wdx + wdy * wdy + wdz * wdz);
							float c = Math.abs(wdy) / len;
							float m = 1 - c;
							float m2 = m * m;
							float fres = 0.05F + 0.95F * m2 * m2 * m;
							float mixR = 0.30F + 0.62F * fres;
							float px = v.cx + z * wdx;
							float pz = v.cz + z * wdz;
							int rxp = ((int) (px * 3.0F)) & 63;
							int rzp = ((int) (pz * 3.0F)) & 63;
							float amp = 2.2F / (1 + z * 0.04F) * (w / 1920.0F + 0.5F);
							float ox = ripple[(rzp * 64 + rxp) * 2] * amp;
							float oy = ripple[(rzp * 64 + rxp) * 2 + 1] * amp * 0.6F;
							reflectionAt(refl, (x + ox) * refl.w / w, (y + oy) * refl.h / t.h, sc);
							// Lights and bright shapes mirror; dim shores fade to the water's own colour (no grey smudges).
							float rl = Math.max(sc[0], Math.max(sc[1], sc[2]));
							mixR *= rl >= 0.22F ? 1 : 0.45F + 0.55F * rl / 0.22F;
							cr = cr * (1 - mixR) + sc[0] * mixR;
							cg = cg * (1 - mixR) + sc[1] * mixR;
							cb = cb * (1 - mixR) + sc[2] * mixR;
						}
					} else {
						// The texture's own colour (tinted): the most any light can make of it.
						float capR = ((texel >> 16) & 255) * tr * unexpose;
						float capG = ((texel >> 8) & 255) * tg * unexpose;
						float capB = (texel & 255) * tb * unexpose;
						if (emissive) {
							// A light's own block draws as the game draws it, at full light: its texture, one to one (iron stays iron).
							cr = capR;
							cg = capG;
							cb = capB;
							// Its flame (the warm, bright texels) shines on through the night air.
							int tr8 = (texel >> 16) & 255;
							int tb8 = texel & 255;
							int mx = Math.max(tr8, Math.max((texel >> 8) & 255, tb8));
							float warm = (tr8 - tb8 - 24) / 48.0F;
							float mk = (mx - 118) / 72.0F * (warm < 0 ? 0 : warm > 1 ? 1 : warm);
							glowK = mk < 0 ? 0 : mk > 1 ? 1 : mk;
						} else {
							cr = toneFast(((texel >> 16) & 255) * tr * lr);
							cg = toneFast(((texel >> 8) & 255) * tg * lg);
							cb = toneFast((texel & 255) * tb * lb);
							// No light makes a surface brighter than its texture (grass stays grass by a lamp); full block light is the
							// game's warm white (its light map near full: 1, 0.9, 0.76).
							cr = cr > capR ? capR : cr;
							cg = cg > capG * 0.9F ? capG * 0.9F : cg;
							cb = cb > capB * 0.76F ? capB * 0.76F : cb;
						}
					}
					if (glowK > 0 && fog > 0.001F) {
						// A lamp shines through the haze: its lit texels keep most of their light over distance.
						float kf = keep + fog * 0.8F * glowK;
						float back = (1 - kf) / fog;
						cr = cr * kf + fogR * back;
						cg = cg * kf + fogG * back;
						cb = cb * kf + fogB * back;
					} else {
						cr = cr * keep + fogR;
						cg = cg * keep + fogG;
						cb = cb * keep + fogB;
					}
					int ir = (int) (cr * 255 + 0.5F);
					int ig = (int) (cg * 255 + 0.5F);
					int ib2 = (int) (cb * 255 + 0.5F);
					colour[row + x] = (ir > 255 ? 255 : ir) << 16 | (ig > 255 ? 255 : ig) << 8 | (ib2 > 255 ? 255 : ib2);
					depth[row + x] = z;
					if (dq != null) {
						dq[row + x] = k;
					}
				}
			}
		}
		// The sky where nothing was drawn.
		float[] c = new float[3];
		for (int y = rowStart; y < rowEnd; y++) {
			int row = y * w;
			float dvy = v.ay * y + v.by;
			for (int x = 0; x < w; x++) {
				if (depth[row + x] != Float.POSITIVE_INFINITY) {
					continue;
				}
				float dvx = v.ax * x + v.bx;
				float wdx = v.rx * dvx + v.ux * dvy + v.fx;
				float wdy = v.ry * dvx + v.uy * dvy + v.fy;
				float wdz = v.rz * dvx + v.uz * dvy + v.fz;
				sky.colour(wdx, wdy, wdz, c, v.mirror ? MIRRORED_DECK : 1.0F);
				int ir = (int) (tone(c[0] * exposure) * 255 + 0.5F);
				int ig = (int) (tone(c[1] * exposure) * 255 + 0.5F);
				int ib = (int) (tone(c[2] * exposure) * 255 + 0.5F);
				colour[row + x] = Math.min(255, ir) << 16 | Math.min(255, ig) << 8 | Math.min(255, ib);
			}
		}
		// Stars in this band: small squares as the game draws them, about one 360th of the height, the faint ones smaller.
		int starSize = Math.max(1, Math.round(t.h / 360.0F * starScale));
		for (int k = 0; k < stars.length / 4; k++) {
			float sx = stars[k * 4];
			float sy = stars[k * 4 + 1];
			float sz = stars[k * 4 + 2];
			float vx = sx * v.rx + sy * v.ry + sz * v.rz;
			float vy = sx * v.ux + sy * v.uy + sz * v.uz;
			float vz = sx * v.fx + sy * v.fy + sz * v.fz;
			if (vz <= 0.05F) {
				continue;
			}
			float px = (vx / vz - v.bx) / v.ax;
			float py = (vy / vz - v.by) / v.ay;
			int ix = (int) px;
			int iy = (int) py;
			// Blue hour: only the first, brighter stars, high up (none low over the ember band), and none behind the cloud deck.
			float br = Math.min(1, stars[k * 4 + 3] * smooth(0.22F, 0.65F, sy) * 0.8F);
			if (br < 0.2F || sky.clouds) {
				continue;
			}
			int size = br > 0.5F ? starSize : Math.max(1, starSize - 1);
			if (iy + size <= rowStart || iy >= rowEnd || ix < 0 || ix >= w) {
				continue;
			}
			for (int dy = Math.max(0, rowStart - iy); dy < size && iy + dy < rowEnd; dy++) {
				for (int dx = 0; dx < size && ix + dx < w; dx++) {
					int at = (iy + dy) * w + ix + dx;
					if (depth[at] != Float.POSITIVE_INFINITY) {
						continue;
					}
					int col = colour[at];
					int r = Math.min(255, ((col >> 16) & 255) + (int) (br * 205));
					int g = Math.min(255, ((col >> 8) & 255) + (int) (br * 215));
					int bl = Math.min(255, (col & 255) + (int) (br * 235));
					colour[at] = r << 16 | g << 8 | bl;
				}
			}
		}
	}

	private static void reflectionAt(Target refl, float fx, float fy, float[] out) {
		int x = (int) fx;
		int y = (int) fy;
		x = x < 0 ? 0 : x >= refl.w ? refl.w - 1 : x;
		y = y < 0 ? 0 : y >= refl.h ? refl.h - 1 : y;
		int c = refl.colour[y * refl.w + x];
		out[0] = ((c >> 16) & 255) / 255.0F;
		out[1] = ((c >> 8) & 255) / 255.0F;
		out[2] = (c & 255) / 255.0F;
	}

	/** Softens the reflection, more along the vertical (lights on still water draw long streaks). */
	private void blurReflection(Target t) throws Exception {
		int w = t.w;
		int h = t.h;
		int[] src = t.colour.clone();
		AtomicInteger nextRow = new AtomicInteger();
		run(() -> {
			int y;
			while ((y = nextRow.getAndIncrement()) < h) {
				for (int x = 0; x < w; x++) {
					int r = 0;
					int g = 0;
					int b = 0;
					int n = 0;
					for (int dy = -3; dy <= 3; dy++) {
						int yy = y + dy;
						if (yy < 0 || yy >= h) {
							continue;
						}
						for (int dx = -1; dx <= 1; dx++) {
							int xx = x + dx;
							if (xx < 0 || xx >= w) {
								continue;
							}
							int c = src[yy * w + xx];
							r += (c >> 16) & 255;
							g += (c >> 8) & 255;
							b += c & 255;
							n++;
						}
					}
					t.colour[y * w + x] = (r / n) << 16 | (g / n) << 8 | (b / n);
				}
			}
		});
	}

	// ---------------------------------------------------------------------------------------------------------------- post

	/**
	 * The finish, per pixel and nothing else: a light edge falloff (a lens, not a dark frame), a touch more colour, and a soft
	 * shoulder that keeps the lamps' hue. No bloom, no blur, no haze: what's in focus is the whole picture.
	 */
	private void post(Target t, Camera camera, View v) throws Exception {
		int w = t.w;
		int h = t.h;
		int[] col = t.colour;
		float vig = vignette;
		AtomicInteger nextRow = new AtomicInteger();
		run(() -> {
			int y;
			while ((y = nextRow.getAndIncrement()) < h) {
				float vy = (y + 0.5F) / h * 2 - 1;
				int row = y * w;
				for (int x = 0; x < w; x++) {
					int c = col[row + x];
					col[row + x] = grade((c >> 16) & 255, (c >> 8) & 255, c & 255, (x + 0.5F) / w * 2 - 1, vy, vig);
				}
			}
		});
	}

	/** The world direction through pixel (x, y) of {@code v} (x, y at its middle when whole), into {@code out} at {@code at}. */
	private static void ray(View v, float x, float y, float[] out, int at) {
		float dvx = v.ax * x + v.bx;
		float dvy = v.ay * y + v.by;
		out[at] = v.rx * dvx + v.ux * dvy + v.fx;
		out[at + 1] = v.ry * dvx + v.uy * dvy + v.fy;
		out[at + 2] = v.rz * dvx + v.uz * dvy + v.fz;
	}

	/** One pixel's grade (0..255 channels at vx, vy in -1..1 of the frame): the vignette, the saturation, the soft shoulder. */
	private static int grade(float r, float g, float b, float vx, float vy, float vig) {
		float d = (vx * vx * 0.75F + vy * vy) * 0.5F;
		float shade = 1 - vig * d * d * 1.6F - vig * d * 0.35F;
		float lum = r * 0.3F + g * 0.59F + b * 0.11F;
		r = (lum + (r - lum) * SATURATION) * shade;
		g = (lum + (g - lum) * SATURATION) * shade;
		b = (lum + (b - lum) * SATURATION) * shade;
		float top = Math.max(r, Math.max(g, b));
		if (top > 215) {
			float kk = (215 + 40 * (1 - (float) Math.exp(-(top - 215) / 40.0F))) / top;
			r *= kk;
			g *= kk;
			b *= kk;
		}
		int ir = (int) (r + 0.5F);
		int ig = (int) (g + 0.5F);
		int ib = (int) (b + 0.5F);
		return Math.max(0, Math.min(255, ir)) << 16 | Math.max(0, Math.min(255, ig)) << 8 | Math.max(0, Math.min(255, ib));
	}

	/**
	 * How much of each pixel of the last picture ({@code outW × outH}, as {@link #render} returned it) is open sky, 0..255:
	 * the weights its downsampling gave the samples that saw no scene. For the cloud deck's drift. Right after render, on the
	 * thread that called it.
	 */
	public byte[] skyCover(int outW, int outH) {
		Target t = main;
		byte[] out = new byte[outW * outH];
		if (t == null) {
			return out;
		}
		float[] depth = t.depth;
		int w = t.w;
		int h = t.h;
		float sx = (float) w / outW;
		float sy = (float) h / outH;
		boolean down = w != outW || h != outH;
		for (int y = 0; y < outH; y++) {
			for (int x = 0; x < outW; x++) {
				float open = 0;
				if (!down) {
					open = depth[y * w + x] == Float.POSITIVE_INFINITY ? 4 : 0;
				} else {
					// The four bilinear taps downsample() takes, each over its four samples.
					for (int k = 0; k < 4; k++) {
						float fx = (x + 0.25F + 0.5F * (k & 1)) * sx - 0.5F;
						float fy = (y + 0.25F + 0.5F * (k >> 1)) * sy - 0.5F;
						int x0 = Math.max(0, Math.min(w - 1, (int) Math.floor(fx)));
						int y0 = Math.max(0, Math.min(h - 1, (int) Math.floor(fy)));
						int x1 = Math.min(w - 1, x0 + 1);
						int y1 = Math.min(h - 1, y0 + 1);
						float ax = Math.max(0, Math.min(1, fx - x0));
						float ay = Math.max(0, Math.min(1, fy - y0));
						open += (depth[y0 * w + x0] == Float.POSITIVE_INFINITY ? (1 - ax) * (1 - ay) : 0)
							+ (depth[y0 * w + x1] == Float.POSITIVE_INFINITY ? ax * (1 - ay) : 0)
							+ (depth[y1 * w + x0] == Float.POSITIVE_INFINITY ? (1 - ax) * ay : 0)
							+ (depth[y1 * w + x1] == Float.POSITIVE_INFINITY ? ax * ay : 0);
					}
				}
				out[y * outW + x] = (byte) Math.round(open / 4 * 255);
			}
		}
		return out;
	}

	/**
	 * The sky alone, graded as the picture's sky (exposure, tone, vignette, saturation), at the pixels of {@code outW × outH}
	 * that {@code cover} marks (four samples a pixel), into {@code rgb} as 0xRRGGBB; the other pixels are left as they are. The
	 * cloud deck sits where {@link LiveSky#cloudDrift} puts it. The scene isn't drawn: a few rows of noise and gradient.
	 */
	public void skyOnly(Camera camera, int outW, int outH, byte[] cover, int[] rgb) throws Exception {
		View v = View.of(camera, outW, outH);
		float exp = EXPOSURE * camera.ev;
		float vig = vignette;
		AtomicInteger nextRow = new AtomicInteger();
		run(() -> {
			float[] c = new float[3];
			float[] tmp = new float[3];
			float[] centre = new float[3];
			float[] subs = new float[12];
			int y;
			while ((y = nextRow.getAndIncrement()) < outH) {
				int row = y * outW;
				float vy = (y + 0.5F) / outH * 2 - 1;
				for (int x = 0; x < outW; x++) {
					if (cover[row + x] == 0) {
						continue;
					}
					ray(v, x, y, centre, 0);
					for (int k = 0; k < 4; k++) {
						ray(v, x - 0.25F + 0.5F * (k & 1), y - 0.25F + 0.5F * (k >> 1), subs, k * 3);
					}
					sky.colourPixel(centre, subs, c, tmp);
					float r = Math.min(255, (int) (tone(c[0] * exp) * 255 + 0.5F));
					float g = Math.min(255, (int) (tone(c[1] * exp) * 255 + 0.5F));
					float b = Math.min(255, (int) (tone(c[2] * exp) * 255 + 0.5F));
					rgb[row + x] = grade(r, g, b, (x + 0.5F) / outW * 2 - 1, vy, vig);
				}
			}
		});
	}

	/** Averages the larger picture down to {@code out}: four bilinear taps per pixel. */
	private void downsample(Target t, int[] out, int ow, int oh) throws Exception {
		float sx = (float) t.w / ow;
		float sy = (float) t.h / oh;
		int[] c = t.colour;
		int w = t.w;
		int h = t.h;
		AtomicInteger nextRow = new AtomicInteger();
		run(() -> {
			int y;
			while ((y = nextRow.getAndIncrement()) < oh) {
				for (int x = 0; x < ow; x++) {
					float r = 0;
					float g = 0;
					float b = 0;
					for (int k = 0; k < 4; k++) {
						float fx = (x + 0.25F + 0.5F * (k & 1)) * sx - 0.5F;
						float fy = (y + 0.25F + 0.5F * (k >> 1)) * sy - 0.5F;
						int x0 = Math.max(0, Math.min(w - 1, (int) Math.floor(fx)));
						int y0 = Math.max(0, Math.min(h - 1, (int) Math.floor(fy)));
						int x1 = Math.min(w - 1, x0 + 1);
						int y1 = Math.min(h - 1, y0 + 1);
						float ax = Math.max(0, Math.min(1, fx - x0));
						float ay = Math.max(0, Math.min(1, fy - y0));
						int c00 = c[y0 * w + x0];
						int c10 = c[y0 * w + x1];
						int c01 = c[y1 * w + x0];
						int c11 = c[y1 * w + x1];
						float w00 = (1 - ax) * (1 - ay);
						float w10 = ax * (1 - ay);
						float w01 = (1 - ax) * ay;
						float w11 = ax * ay;
						r += ((c00 >> 16) & 255) * w00 + ((c10 >> 16) & 255) * w10 + ((c01 >> 16) & 255) * w01 + ((c11 >> 16) & 255) * w11;
						g += ((c00 >> 8) & 255) * w00 + ((c10 >> 8) & 255) * w10 + ((c01 >> 8) & 255) * w01 + ((c11 >> 8) & 255) * w11;
						b += (c00 & 255) * w00 + (c10 & 255) * w10 + (c01 & 255) * w01 + (c11 & 255) * w11;
					}
					out[y * ow + x] = 0xFF000000 | ((int) (r / 4 + 0.5F)) << 16 | ((int) (g / 4 + 0.5F)) << 8 | (int) (b / 4 + 0.5F);
				}
			}
		});
	}

	// ---------------------------------------------------------------------------------------------------------------- util

	private static final int TONE_STEPS = 1024;
	private static final float[] TONE = new float[TONE_STEPS * 16];

	static {
		for (int k = 0; k < TONE.length; k++) {
			TONE[k] = tone((k + 0.5F) / TONE_STEPS);
		}
	}

	/** {@link #tone} from a table: the per-pixel version. */
	static float toneFast(float x) {
		int k = (int) (x * TONE_STEPS);
		return k <= 0 ? (x <= 0 ? 0 : TONE[0]) : k >= TONE.length ? TONE[TONE.length - 1] : TONE[k];
	}

	private static final float SATURATION = 1.04F;

	/** A filmic tone curve: linear light to 0..1, with a gentle S for contrast (deep shadows, bright lights). */
	static float tone(float x) {
		if (x <= 0) {
			return 0;
		}
		float t = Math.min(1, x * (2.51F * x + 0.03F) / (x * (2.43F * x + 0.59F) + 0.14F));
		float c = t + (t * t * (3 - 2 * t) - t) * 0.38F;
		// A straight toe: the darks keep their steps (a shaded face is dim, never crushed to black).
		return x < 0.25F ? Math.max(c, 0.85F * x) : c;
	}

	static float smooth(float e0, float e1, float x) {
		float t = (x - e0) / (e1 - e0);
		t = t < 0 ? 0 : t > 1 ? 1 : t;
		return t * t * (3 - 2 * t);
	}

	private void run(Runnable job) throws Exception {
		List<Future<?>> jobs = new ArrayList<>(threads);
		for (int k = 0; k < threads; k++) {
			jobs.add(pool.submit(job));
		}
		for (Future<?> f : jobs) {
			f.get();
		}
		if (stop) {
			throw new java.util.concurrent.CancellationException("live background picture stopped");
		}
	}
}

package com.flintclient.client.control.rshift;

import org.jspecify.annotations.Nullable;

/**
 * The studio's still renders (Store cards, the hero, wardrobe tiles, the outfit bar, "The cape alone"): the player model built
 * from its skin the way Minecraft builds it (the same boxes, the same skin layout, the outer layers a half pixel out) wearing a
 * cape the way Minecraft hangs it, or the cape alone as a slab, seen from one angle a little from above, lit as the game lights
 * a model in a menu (top brightest, the sides darker). Drawn once per item and size on a worker into ARGB pixels (two samples a
 * pixel each way, so the edges are smooth; the texels stay sharp), with the soft drop shadow under it baked in. Minecraft 26.x
 * draws only one player picture a frame in a menu, so a grid of cards can't be live players; these never cost a frame. Pure.
 */
final class StudioRender {
	private StudioRender() {
	}

	/** What a render shows. */
	enum Shot {
		/** The player (the skin given) wearing the cape, from behind three-quarter. */
		WEARING,
		/** The cape alone, hanging straight, as a slab. */
		SLAB
	}

	/** Model geometry, built per render: each quad 4 × (x, y, z, u, v), then its texture (0 skin, 1 cape). */
	private static final class Mesh {
		float[] v = new float[64 * 20];
		int[] tex = new int[64];
		int quads;

		void quad(int texture, float[] corners) {
			if ((quads + 1) * 20 > v.length) {
				v = java.util.Arrays.copyOf(v, v.length * 2);
				tex = java.util.Arrays.copyOf(tex, tex.length * 2);
			}
			System.arraycopy(corners, 0, v, quads * 20, 20);
			tex[quads] = texture;
			quads++;
		}
	}

	/**
	 * A box from ({@code x0}, {@code y0}, {@code z0}) to ({@code x1}, {@code y1}, {@code z1}) in model pixels (y up, the front
	 * facing +z), textured Minecraft's way from ({@code u}, {@code v}) for a {@code w × h × d} box, the texture's pixels scaled by
	 * {@code ku} across and {@code kv} down. {@code turned}: the box is turned half round (the cape: its art faces back).
	 */
	private static void box(Mesh m, int texture, float x0, float y0, float z0, float x1, float y1, float z1, float u, float v, float w, float h,
		float d, float ku, float kv, boolean turned) {
		float fu = u + d;
		float fv = v + d;
		// Front, back, right (-x), left (+x), top, bottom: TL, TR, BR, BL as seen from outside.
		float[][] faces = {
			{x0, y1, z1, fu, fv, x1, y1, z1, fu + w, fv, x1, y0, z1, fu + w, fv + h, x0, y0, z1, fu, fv + h},
			{x1, y1, z0, fu + w + d, fv, x0, y1, z0, fu + 2 * w + d, fv, x0, y0, z0, fu + 2 * w + d, fv + h, x1, y0, z0, fu + w + d, fv + h},
			{x0, y1, z0, u, fv, x0, y1, z1, u + d, fv, x0, y0, z1, u + d, fv + h, x0, y0, z0, u, fv + h},
			{x1, y1, z1, fu + w, fv, x1, y1, z0, fu + w + d, fv, x1, y0, z0, fu + w + d, fv + h, x1, y0, z1, fu + w, fv + h},
			{x0, y1, z0, fu, v, x1, y1, z0, fu + w, v, x1, y1, z1, fu + w, v + d, x0, y1, z1, fu, v + d},
			{x0, y0, z1, fu + w, v, x1, y0, z1, fu + 2 * w, v, x1, y0, z0, fu + 2 * w, v + d, x0, y0, z0, fu + w, v + d}};
		float cx = (x0 + x1) / 2;
		float cz = (z0 + z1) / 2;
		for (float[] f : faces) {
			float[] q = f.clone();
			for (int i = 0; i < 4; i++) {
				if (turned) {
					q[i * 5] = 2 * cx - q[i * 5];
					q[i * 5 + 2] = 2 * cz - q[i * 5 + 2];
				}
				q[i * 5 + 3] *= ku;
				q[i * 5 + 4] *= kv;
			}
			m.quad(texture, q);
		}
	}

	/** Turns the quads from {@code from} on about the x axis by {@code rad} round ({@code py}, {@code pz}). */
	private static void turnX(Mesh m, int from, float rad, float py, float pz) {
		float c = (float) Math.cos(rad);
		float s = (float) Math.sin(rad);
		for (int q = from; q < m.quads; q++) {
			for (int i = 0; i < 4; i++) {
				int at = q * 20 + i * 5;
				float dy = m.v[at + 1] - py;
				float dz = m.v[at + 2] - pz;
				m.v[at + 1] = py + dy * c - dz * s;
				m.v[at + 2] = pz + dy * s + dz * c;
			}
		}
	}

	/** Turns the quads from {@code from} on about the z axis by {@code rad} round ({@code px}, {@code py}). */
	private static void turnZ(Mesh m, int from, float rad, float px, float py) {
		float c = (float) Math.cos(rad);
		float s = (float) Math.sin(rad);
		for (int q = from; q < m.quads; q++) {
			for (int i = 0; i < 4; i++) {
				int at = q * 20 + i * 5;
				float dx = m.v[at] - px;
				float dy = m.v[at + 1] - py;
				m.v[at] = px + dx * c - dy * s;
				m.v[at + 1] = py + dx * s + dy * c;
			}
		}
	}

	/** One limb or the head: the base box and its outer layer (a half pixel out each way, or a whole one for the hat). */
	private static void part(Mesh m, float x0, float y0, float z0, float x1, float y1, float z1, int u, int v, int ou, int ov, int w, int h, int d,
		float grow) {
		box(m, 0, x0, y0, z0, x1, y1, z1, u, v, w, h, d, 1, 1, false);
		box(m, 0, x0 - grow, y0 - grow, z0 - grow, x1 + grow, y1 + grow, z1 + grow, ou, ov, w, h, d, 1, 1, false);
	}

	/**
	 * Renders a {@code width × height} ARGB picture (transparent around the model).
	 *
	 * @param skin a 64 × 64 skin (null: none, for {@link Shot#SLAB})
	 * @param cape the cape texture (a 64 × 32 layout at any multiple; an animation strip's first frame is used), or null
	 * @param yawDeg 0 faces the viewer, 180 shows the back
	 * @param pitchDeg the camera's height, degrees looking down
	 * @param feet where the feet (a slab: its bottom) stand, a fraction of the height down
	 * @param tall how much of the height the model takes (the player 32 pixels, a slab 16)
	 */
	static int[] render(Shot shot, int @Nullable [] skin, boolean slim, int @Nullable [] cape, int capeW, int capeH, float yawDeg, float pitchDeg,
		int width, int height, float feet, float tall) {
		Mesh m = new Mesh();
		float lean = 0;
		if (shot == Shot.WEARING && skin != null) {
			int arm = slim ? 3 : 4;
			// Legs, body, head (Minecraft's boxes, the feet at y 0), then the arms, a little away from the body.
			part(m, -4, 0, -2, 0, 12, 2, 0, 16, 0, 32, 4, 12, 4, 0.25F);
			part(m, 0, 0, -2, 4, 12, 2, 16, 48, 0, 48, 4, 12, 4, 0.25F);
			part(m, -4, 12, -2, 4, 24, 2, 16, 16, 16, 32, 8, 12, 4, 0.25F);
			part(m, -4, 24, -4, 4, 32, 4, 0, 0, 32, 0, 8, 8, 8, 0.5F);
			int from = m.quads;
			part(m, -4 - arm, 12, -2, -4, 24, 2, 40, 16, 40, 32, arm, 12, 4, 0.25F);
			turnZ(m, from, -0.05F, -5, 22);
			from = m.quads;
			part(m, 4, 12, -2, 4 + arm, 24, 2, 32, 48, 48, 48, arm, 12, 4, 0.25F);
			turnZ(m, from, 0.05F, 5, 22);
			lean = (float) Math.toRadians(8);
		}
		if (cape != null && capeW > 0 && capeH > 0) {
			// The cape: Minecraft's 10 × 16 × 1 box from (0, 0) of a 64 × 32 layout, its art facing back, hung from the top of the back.
			int frameH = Math.min(capeH, Math.max(1, capeW / 2));
			float ku = capeW / 64.0F;
			float kv = frameH / 32.0F;
			int from = m.quads;
			box(m, 1, -5, 8, -3, 5, 24, -2, 0, 0, 10, 16, 1, ku, kv, true);
			if (lean != 0) {
				turnX(m, from, lean, 24, -2);
			}
		}
		if (m.quads == 0) {
			return new int[width * height];
		}
		int ss = 2;
		int w = width * ss;
		int h = height * ss;
		float yaw = (float) Math.toRadians(yawDeg);
		float pitch = (float) Math.toRadians(pitchDeg);
		float cy = (float) Math.cos(yaw);
		float sy = (float) Math.sin(yaw);
		float cp = (float) Math.cos(pitch);
		float sp = (float) Math.sin(pitch);
		float modelTall = shot == Shot.SLAB ? 16 : 32;
		float bottom = shot == Shot.SLAB ? 8 : 0;
		float scale = tall * h / modelTall;
		float baseY = feet * h;
		float centreX = w / 2.0F;
		int n = m.quads * 4;
		float[] sx = new float[n];
		float[] syy = new float[n];
		float[] sd = new float[n];
		for (int i = 0; i < n; i++) {
			float x = m.v[i * 5];
			float y = m.v[i * 5 + 1] - bottom;
			float z = m.v[i * 5 + 2];
			// The model turns about its vertical axis; the camera looks down a little.
			float rx = x * cy + z * sy;
			float rz = -x * sy + z * cy;
			float ry = y * cp - rz * sp;
			float rd = rz * cp + y * sp;
			sx[i] = centreX + rx * scale;
			syy[i] = baseY - ry * scale;
			sd[i] = rd * scale;
		}
		// A slab is centred on its own middle, not on the body's.
		if (shot == Shot.SLAB) {
			float min = Float.MAX_VALUE;
			float max = -Float.MAX_VALUE;
			for (int i = 0; i < n; i++) {
				min = Math.min(min, sx[i]);
				max = Math.max(max, sx[i]);
			}
			float shift = centreX - (min + max) / 2;
			for (int i = 0; i < n; i++) {
				sx[i] += shift;
			}
		}
		int[] big = new int[w * h];
		float[] depth = new float[w * h];
		java.util.Arrays.fill(depth, -Float.MAX_VALUE);
		for (int q = 0; q < m.quads; q++) {
			int v0 = q * 4;
			// The face's normal in view space (from its corners): skipped when it faces away.
			float ax = sx[v0 + 1] - sx[v0];
			float ay = -(syy[v0 + 1] - syy[v0]);
			float az = sd[v0 + 1] - sd[v0];
			float bx = sx[v0 + 3] - sx[v0];
			float by = -(syy[v0 + 3] - syy[v0]);
			float bz = sd[v0 + 3] - sd[v0];
			// Normal = (BL - TL) x (TR - TL).
			float nx = by * az - bz * ay;
			float ny = bz * ax - bx * az;
			float nz = bx * ay - by * ax;
			float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
			if (len < 1e-6F) {
				continue;
			}
			nx /= len;
			ny /= len;
			nz /= len;
			if (nz <= 0.0005F) {
				continue;
			}
			// A menu's light: the top brightest, the faces toward the viewer next, the sides darker.
			float shade = Math.max(0.45F, Math.min(1.0F, 0.62F + 0.38F * ny + 0.24F * nz - 0.06F * nx));
			int[] texture = m.tex[q] == 0 ? skin : cape;
			if (texture == null) {
				continue;
			}
			int tw = m.tex[q] == 0 ? 64 : capeW;
			int th = m.tex[q] == 0 ? 64 : capeH;
			int limitV = m.tex[q] == 0 ? 64 : Math.min(capeH, Math.max(1, capeW / 2));
			int at = q * 20;
			triangle(m.v, at, 0, 1, 2, v0, sx, syy, sd, shade, texture, tw, th, limitV, w, h, depth, big);
			triangle(m.v, at, 0, 2, 3, v0, sx, syy, sd, shade, texture, tw, th, limitV, w, h, depth, big);
		}
		int[] out = new int[width * height];
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				int a = 0;
				int r = 0;
				int g = 0;
				int b = 0;
				for (int j = 0; j < ss; j++) {
					for (int i = 0; i < ss; i++) {
						int c = big[(y * ss + j) * w + x * ss + i];
						int ca = c >>> 24;
						a += ca;
						r += ((c >> 16) & 0xFF) * ca;
						g += ((c >> 8) & 0xFF) * ca;
						b += (c & 0xFF) * ca;
					}
				}
				if (a > 0) {
					out[y * width + x] = (a / (ss * ss)) << 24 | (r / a) << 16 | (g / a) << 8 | b / a;
				}
			}
		}
		return withShadow(out, width, height, Math.max(1, Math.round(height * 0.03F)), Math.max(1, Math.round(height * 0.045F)), 0.28F);
	}

	/**
	 * {@code pixels} over their own soft shadow: their shape {@code dy} pixels lower, blurred {@code blur} pixels each way (three box
	 * passes), black at {@code alpha} (CSS {@code drop-shadow(0 dy blur)}).
	 */
	private static int[] withShadow(int[] pixels, int w, int h, int dy, int blur, float alpha) {
		float[] mask = new float[w * h];
		for (int y = 0; y < h; y++) {
			int from = y - dy;
			if (from < 0) {
				continue;
			}
			for (int x = 0; x < w; x++) {
				mask[y * w + x] = (pixels[from * w + x] >>> 24) / 255.0F;
			}
		}
		float[] tmp = new float[w * h];
		int r = Math.max(1, blur / 2);
		for (int pass = 0; pass < 3; pass++) {
			boxBlur(mask, tmp, w, h, r, true);
			boxBlur(tmp, mask, w, h, r, false);
		}
		int[] out = new int[w * h];
		for (int i = 0; i < out.length; i++) {
			float sa = mask[i] * alpha;
			int c = pixels[i];
			float ca = (c >>> 24) / 255.0F;
			float oa = ca + sa * (1 - ca);
			if (oa <= 0.002F) {
				continue;
			}
			// The model over black: its colour weighted by its own alpha, the shadow adds only alpha.
			float k = ca / oa;
			int rr = Math.round(((c >> 16) & 0xFF) * k);
			int gg = Math.round(((c >> 8) & 0xFF) * k);
			int bb = Math.round((c & 0xFF) * k);
			out[i] = Math.round(oa * 255) << 24 | rr << 16 | gg << 8 | bb;
		}
		return out;
	}

	private static void boxBlur(float[] src, float[] dst, int w, int h, int r, boolean across) {
		float norm = 1.0F / (2 * r + 1);
		if (across) {
			for (int y = 0; y < h; y++) {
				float sum = 0;
				int row = y * w;
				for (int i = -r; i <= r; i++) {
					sum += src[row + Math.max(0, Math.min(w - 1, i))];
				}
				for (int x = 0; x < w; x++) {
					dst[row + x] = sum * norm;
					sum += src[row + Math.min(w - 1, x + r + 1)] - src[row + Math.max(0, x - r)];
				}
			}
		} else {
			for (int x = 0; x < w; x++) {
				float sum = 0;
				for (int i = -r; i <= r; i++) {
					sum += src[Math.max(0, Math.min(h - 1, i)) * w + x];
				}
				for (int y = 0; y < h; y++) {
					dst[y * w + x] = sum * norm;
					sum += src[Math.min(h - 1, y + r + 1) * w + x] - src[Math.max(0, y - r) * w + x];
				}
			}
		}
	}

	private static void triangle(float[] mv, int at, int i0, int i1, int i2, int v0, float[] sx, float[] sy, float[] sd, float shade, int[] tex,
		int texW, int texH, int limitV, int w, int h, float[] depth, int[] out) {
		float x0 = sx[v0 + i0];
		float y0 = sy[v0 + i0];
		float x1 = sx[v0 + i1];
		float y1 = sy[v0 + i1];
		float x2 = sx[v0 + i2];
		float y2 = sy[v0 + i2];
		float area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0);
		if (Math.abs(area) < 1e-6F) {
			return;
		}
		int minX = Math.max(0, (int) Math.floor(Math.min(x0, Math.min(x1, x2))));
		int maxX = Math.min(w - 1, (int) Math.ceil(Math.max(x0, Math.max(x1, x2))));
		int minY = Math.max(0, (int) Math.floor(Math.min(y0, Math.min(y1, y2))));
		int maxY = Math.min(h - 1, (int) Math.ceil(Math.max(y0, Math.max(y1, y2))));
		float u0 = mv[at + i0 * 5 + 3];
		float t0 = mv[at + i0 * 5 + 4];
		float u1 = mv[at + i1 * 5 + 3];
		float t1 = mv[at + i1 * 5 + 4];
		float u2 = mv[at + i2 * 5 + 3];
		float t2 = mv[at + i2 * 5 + 4];
		float d0 = sd[v0 + i0];
		float d1 = sd[v0 + i1];
		float d2 = sd[v0 + i2];
		for (int y = minY; y <= maxY; y++) {
			float fy = y + 0.5F;
			for (int x = minX; x <= maxX; x++) {
				float fx = x + 0.5F;
				float w0 = ((x1 - fx) * (y2 - fy) - (x2 - fx) * (y1 - fy)) / area;
				float w1 = ((x2 - fx) * (y0 - fy) - (x0 - fx) * (y2 - fy)) / area;
				float w2 = 1 - w0 - w1;
				if (w0 < -1e-4F || w1 < -1e-4F || w2 < -1e-4F) {
					continue;
				}
				float d = w0 * d0 + w1 * d1 + w2 * d2;
				int cell = y * w + x;
				if (d <= depth[cell]) {
					continue;
				}
				float u = w0 * u0 + w1 * u1 + w2 * u2;
				float t = w0 * t0 + w1 * t1 + w2 * t2;
				int tx = Math.min(texW - 1, Math.max(0, (int) u));
				int ty = Math.min(limitV - 1, Math.max(0, (int) t));
				int c = tex[ty * texW + tx];
				if ((c >>> 24) < 26) {
					continue;
				}
				depth[cell] = d;
				int r = (int) (((c >> 16) & 0xFF) * shade);
				int g = (int) (((c >> 8) & 0xFF) * shade);
				int b = (int) ((c & 0xFF) * shade);
				out[cell] = 0xFF000000 | r << 16 | g << 8 | b;
			}
		}
	}

	/**
	 * A cape's accent: the alpha-weighted mean of its outer back face (u 1..11, v 1..17 of the 64 × 32 layout) as HSL, its
	 * saturation held to [0.35, 0.75] and its lightness set to 0.45; a black, white or grey cape (saturation under 0.12) is
	 * neutral grey. Opaque ARGB.
	 */
	static int accent(int[] cape, int capeW, int capeH) {
		int frameH = Math.min(capeH, Math.max(1, capeW / 2));
		float ku = capeW / 64.0F;
		float kv = frameH / 32.0F;
		int x0 = Math.round(ku);
		int x1 = Math.max(x0 + 1, Math.round(11 * ku));
		int y0 = Math.round(kv);
		int y1 = Math.max(y0 + 1, Math.round(17 * kv));
		double sa = 0;
		double sr = 0;
		double sg = 0;
		double sb = 0;
		int step = Math.max(1, (x1 - x0) / 64);
		for (int y = y0; y < Math.min(frameH, y1); y += step) {
			for (int x = x0; x < Math.min(capeW, x1); x += step) {
				int c = cape[y * capeW + x];
				double a = (c >>> 24) / 255.0;
				sa += a;
				sr += a * ((c >> 16) & 0xFF);
				sg += a * ((c >> 8) & 0xFF);
				sb += a * (c & 0xFF);
			}
		}
		if (sa <= 0) {
			return 0xFF808080;
		}
		float r = (float) (sr / sa / 255);
		float g = (float) (sg / sa / 255);
		float b = (float) (sb / sa / 255);
		float max = Math.max(r, Math.max(g, b));
		float min = Math.min(r, Math.min(g, b));
		float l = (max + min) / 2;
		float d = max - min;
		float s = d == 0 ? 0 : d / (1 - Math.abs(2 * l - 1));
		if (s < 0.12F) {
			return 0xFF808080;
		}
		float hue;
		if (d == 0) {
			hue = 0;
		} else if (max == r) {
			hue = ((g - b) / d) % 6;
		} else if (max == g) {
			hue = (b - r) / d + 2;
		} else {
			hue = (r - g) / d + 4;
		}
		hue *= 60;
		if (hue < 0) {
			hue += 360;
		}
		s = Math.max(0.35F, Math.min(0.75F, s));
		return hsl(hue, s, 0.45F);
	}

	static int hsl(float h, float s, float l) {
		float c = (1 - Math.abs(2 * l - 1)) * s;
		float x = c * (1 - Math.abs((h / 60) % 2 - 1));
		float m = l - c / 2;
		float r;
		float g;
		float b;
		if (h < 60) {
			r = c; g = x; b = 0;
		} else if (h < 120) {
			r = x; g = c; b = 0;
		} else if (h < 180) {
			r = 0; g = c; b = x;
		} else if (h < 240) {
			r = 0; g = x; b = c;
		} else if (h < 300) {
			r = x; g = 0; b = c;
		} else {
			r = c; g = 0; b = x;
		}
		return 0xFF000000 | Math.round((r + m) * 255) << 16 | Math.round((g + m) * 255) << 8 | Math.round((b + m) * 255);
	}
}

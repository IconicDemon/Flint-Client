package com.flintclient.client.backdrop.live;

import java.util.Arrays;

/**
 * The scene as flat quads, each a parallelogram {@code O + s·E1 + t·E2} (s, t in 0..1) with its texture mapping, tint, flags
 * and baked light: what the renderer draws. Faces hidden by a full neighbour are never made. Arrays, not objects: the
 * renderer walks tens of thousands of quads a frame. Platform-free and pure.
 */
public final class LiveMesh {
	/** Floats per quad: O(0-2) E1(3-5) E2(6-8) N(9-11) U0 Us Ut V0 Vs Vt(12-17) emit rgb(18-20) spare(21-23). */
	static final int F = 24;
	/** Ints per quad: texture, tint, flags, lightmap offset, lightmap columns (along s), lightmap rows (along t). */
	static final int I = 6;

	static final int CUTOUT = 1;
	static final int WATER = 2;
	static final int EMISSIVE = 4;
	static final int DOUBLE = 8;
	static final int CROSS = 16;
	static final int LEAF = 32;
	/** A merged face: its texture repeats once per block. */
	static final int REPEAT = 64;

	float[] f = new float[F * 4096];
	int[] i = new int[I * 4096];
	int count;
	/** Baked light, RGB per lightmap texel (offset and size per quad). */
	float[] light = new float[0];
	/** Point lights: x, y, z, r, g, b per light. */
	float[] lights = new float[0];
	int lightCount;

	private final LiveScene scene;
	private final LiveTextures textures;

	private LiveMesh(LiveScene scene, LiveTextures textures) {
		this.scene = scene;
		this.textures = textures;
	}

	public int quads() {
		return count;
	}

	/** Every visible face of {@code scene}. */
	public static LiveMesh of(LiveScene scene, LiveTextures textures) {
		LiveMesh m = new LiveMesh(scene, textures);
		m.build();
		return m;
	}

	private void build() {
		float[] lightList = new float[6 * 64];
		int lights = 0;
		for (int y = 0; y < scene.sy; y++) {
			for (int z = 0; z < scene.sz; z++) {
				for (int x = 0; x < scene.sx; x++) {
					LiveScene.Block b = scene.get(x, y, z);
					if (b == null) {
						continue;
					}
					switch (b.shape) {
						case LiveScene.CROSS -> cross(b, x, y, z);
						case LiveScene.BOXES -> boxes(b, x, y, z);
						case LiveScene.MODEL -> model(b, x, y, z);
						default -> {
						}
					}
					if (b.light != null) {
						if ((lights + 1) * 6 > lightList.length) {
							lightList = Arrays.copyOf(lightList, lightList.length * 2);
						}
						lightList[lights * 6] = x + 0.5F;
						lightList[lights * 6 + 1] = y + b.lightY;
						lightList[lights * 6 + 2] = z + 0.5F;
						lightList[lights * 6 + 3] = b.light[0];
						lightList[lights * 6 + 4] = b.light[1];
						lightList[lights * 6 + 5] = b.light[2];
						lights++;
					}
				}
			}
		}
		greedy();
		this.lights = Arrays.copyOf(lightList, lights * 6);
		this.lightCount = lights;
		f = Arrays.copyOf(f, count * F);
		i = Arrays.copyOf(i, count * I);
	}

	/** Lightmap texels per block along a merged face (whole faces of single blocks get 4 × 4). */
	private static final int PER_BLOCK = 4;
	private static final int MAX_LM = 48;

	/**
	 * Every exposed face of the full cubes, leaves and the water's surface, merged where the same block's faces lie side by
	 * side in one plane (one quad for a run of grass, its texture repeating per block and its light baked over the whole): far
	 * fewer quads to draw, the same picture.
	 */
	private void greedy() {
		int sx = scene.sx;
		int sy = scene.sy;
		int sz = scene.sz;
		for (int face = 0; face < 6; face++) {
			int[] st = STEP[face];
			int na;
			int nb;
			int nd;
			if (face == LiveScene.UP || face == LiveScene.DOWN) {
				na = sx;
				nb = sz;
				nd = sy;
			} else if (face == LiveScene.NORTH || face == LiveScene.SOUTH) {
				na = sx;
				nb = sy;
				nd = sz;
			} else {
				na = sz;
				nb = sy;
				nd = sx;
			}
			int[] mask = new int[na * nb];
			for (int d = 0; d < nd; d++) {
				// A slice of full blocks' faces that every camera sees from behind: the renderer would cull each face anyway.
				boolean unseen = unseen(face, d);
				boolean any = false;
				for (int b = 0; b < nb; b++) {
					for (int a = 0; a < na; a++) {
						int x;
						int y;
						int z;
						if (face == LiveScene.UP || face == LiveScene.DOWN) {
							x = a;
							z = b;
							y = d;
						} else if (face == LiveScene.NORTH || face == LiveScene.SOUTH) {
							x = a;
							y = b;
							z = d;
						} else {
							z = a;
							y = b;
							x = d;
						}
						int id = scene.raw(x, y, z);
						int m2 = 0;
						if (id != 0) {
							LiveScene.Block blk = scene.palette.get(id);
							if (blk.shape == LiveScene.CUBE || blk.shape == LiveScene.LEAVES) {
								if (!(unseen && blk.shape == LiveScene.CUBE) && !hides(blk, x + st[0], y + st[1], z + st[2])) {
									m2 = id;
								}
							} else if (blk.shape == LiveScene.WATER && face == LiveScene.UP) {
								LiveScene.Block above = scene.get(x, y + 1, z);
								if (above == null || !(above.shape == LiveScene.WATER || above.opaqueCube())) {
									m2 = id;
								}
							}
						}
						mask[b * na + a] = m2;
						any |= m2 != 0;
					}
				}
				if (!any) {
					continue;
				}
				for (int b = 0; b < nb; b++) {
					for (int a = 0; a < na; ) {
						int id = mask[b * na + a];
						if (id == 0) {
							a++;
							continue;
						}
						int w = 1;
						while (a + w < na && mask[b * na + a + w] == id && w < 16) {
							w++;
						}
						int h = 1;
						grow:
						while (b + h < nb && h < 16) {
							for (int k = 0; k < w; k++) {
								if (mask[(b + h) * na + a + k] != id) {
									break grow;
								}
							}
							h++;
						}
						for (int kb = 0; kb < h; kb++) {
							for (int ka = 0; ka < w; ka++) {
								mask[(b + kb) * na + a + ka] = 0;
							}
						}
						merged(scene.palette.get(id), face, a, b, d, w, h);
						a += w;
					}
				}
			}
		}
	}

	/**
	 * How far (blocks) a camera may stray from its place (a move's crane arc, a move cut short and re-aimed) and still never see a
	 * face {@link #unseen} drops.
	 */
	static final float VIEW_MARGIN = 8;

	/**
	 * Whether the faces of slice {@code d} turned {@code face}'s way have every camera place, and its reflection in the water,
	 * more than {@link #VIEW_MARGIN} behind their plane. A full block's face seen from behind is never drawn (the renderer
	 * culls it), and from there it hides nothing: dropping it changes no picture. The far sides of the hills, the mountains'
	 * tops above the eye, and so on.
	 */
	private boolean unseen(int face, int d) {
		float[] v = scene.viewpoints;
		if (v == null) {
			return false;
		}
		float plane = face == LiveScene.UP || face == LiveScene.SOUTH || face == LiveScene.EAST ? d + 1 : d;
		int axis = face == LiveScene.UP || face == LiveScene.DOWN ? 1 : face == LiveScene.NORTH || face == LiveScene.SOUTH ? 2 : 0;
		boolean positive = face == LiveScene.UP || face == LiveScene.SOUTH || face == LiveScene.EAST;
		for (int k = 0; k + 2 < v.length; k += 3) {
			for (int mirror = 0; mirror < 2; mirror++) {
				float c = v[k + axis];
				if (mirror == 1) {
					if (axis != 1 || Float.isNaN(scene.waterY)) {
						continue;
					}
					c = 2 * scene.waterY - c;
				}
				// In front of the face (on its outward side) by more than minus the margin: it may be seen.
				float front = positive ? c - plane : plane - c;
				if (front > -VIEW_MARGIN) {
					return false;
				}
			}
		}
		return true;
	}

	/** Whether the column under (x, z) is lit coarsely ({@link LiveScene#coarseLight}): half the light texels a block. */
	private boolean coarse(float x, float z) {
		boolean[] c = scene.coarseLight;
		int cx = (int) Math.floor(x);
		int cz = (int) Math.floor(z);
		return c != null && cx >= 0 && cz >= 0 && cx < scene.sx && cz < scene.sz && c[cz * scene.sx + cx];
	}

	/** One merged rectangle: {@code w} along the slice's first axis from {@code a}, {@code h} along its second from {@code b}. */
	private void merged(LiveScene.Block blk, int face, int a, int b, int d, int w, int h) {
		boolean isWater = blk.shape == LiveScene.WATER;
		int tex = blk.tex[face];
		float tw = textures.width(tex);
		float th = textures.height(tex);
		float ox;
		float oy;
		float oz;
		float e1x = 0;
		float e1z = 0;
		float e2y = 0;
		float e2z = 0;
		float nx = 0;
		float ny = 0;
		float nz = 0;
		switch (face) {
			case LiveScene.UP -> {
				ox = a;
				oy = d + (isWater ? 14 / 16.0F : 1);
				oz = b;
				e1x = w;
				e2z = h;
				ny = 1;
			}
			case LiveScene.DOWN -> {
				ox = a;
				oy = d;
				oz = b + h;
				e1x = w;
				e2z = -h;
				ny = -1;
			}
			case LiveScene.NORTH -> {
				ox = a + w;
				oy = b + h;
				oz = d;
				e1x = -w;
				e2y = -h;
				nz = -1;
			}
			case LiveScene.SOUTH -> {
				ox = a;
				oy = b + h;
				oz = d + 1;
				e1x = w;
				e2y = -h;
				nz = 1;
			}
			case LiveScene.WEST -> {
				ox = d;
				oy = b + h;
				oz = a;
				e1z = w;
				e2y = -h;
				nx = -1;
			}
			default -> {
				ox = d + 1;
				oy = b + h;
				oz = a + w;
				e1z = -w;
				e2y = -h;
				nx = 1;
			}
		}
		int flags = REPEAT | (blk.shape == LiveScene.LEAVES ? LEAF | CUTOUT : 0) | (isWater ? WATER : 0) | (blk.emit != null ? EMISSIVE : 0);
		add(ox, oy, oz, e1x, 0, e1z, 0, e2y, e2z, nx, ny, nz, tex, 0, w * tw, 0, 0, 0, h * th, blk.tint[face], flags, blk.emit, blk.id);
		int q = (count - 1) * I;
		int per = isWater || coarse(ox + 0.5F * e1x, oz + 0.5F * (e1z + e2z)) ? 2 : PER_BLOCK;
		i[q + 4] = Math.min(MAX_LM, Math.max(2, w * per));
		i[q + 5] = Math.min(MAX_LM, Math.max(2, h * per));
	}

	private static final int[][] STEP = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};

	private boolean hides(LiveScene.Block self, int x, int y, int z) {
		if (!scene.inside(x, y, z)) {
			// Past the scene's edge: never seen from inside, so never drawn (except the sky above).
			return y >= 0 && y < scene.sy;
		}
		LiveScene.Block n = scene.get(x, y, z);
		if (n == null) {
			return false;
		}
		if (n.opaqueCube()) {
			return true;
		}
		// The same shape against itself (a path beside a path, glass beside glass): the faces between meet exactly and are
		// never seen (only faces on the block's boundary get here).
		if (n == self && (self.shape == LiveScene.BOXES || self.shape == LiveScene.MODEL)) {
			return true;
		}
		// Leaves are the game's fancy leaves: cut out, so the faces between two leaf blocks show through the holes.
		return false;
	}

	private void cube(LiveScene.Block b, int x, int y, int z) {
		for (int face = 0; face < 6; face++) {
			int[] s = STEP[face];
			if (hides(b, x + s[0], y + s[1], z + s[2])) {
				continue;
			}
			int flags = b.shape == LiveScene.LEAVES ? LEAF : 0;
			face(b, face, x, y, z, 0, 0, 0, 16, 16, 16, b.tex[face], null, b.tint[face], flags, b.emit);
		}
	}

	private void water(LiveScene.Block b, int x, int y, int z) {
		LiveScene.Block above = scene.get(x, y + 1, z);
		if (above != null && (above.shape == LiveScene.WATER || above.opaqueCube())) {
			return;
		}
		face(b, LiveScene.UP, x, y, z, 0, 0, 0, 16, 14, 16, b.tex[LiveScene.UP], null, b.tint[LiveScene.UP], WATER, null);
	}

	private void cross(LiveScene.Block b, int x, int y, int z) {
		float h = b.crossHalf;
		float cx = x + 0.5F;
		float cz = z + 0.5F;
		int t = b.tex[0];
		float w = textures.width(t);
		float hgt = textures.height(t);
		int flags = CUTOUT | DOUBLE | CROSS | (b.emit != null ? EMISSIVE : 0);
		float nx = 0.7071F;
		float top = y + 1 - b.crossDrop;
		add(cx - h, top, cz - h, 2 * h, 0, 2 * h, 0, -1, 0, nx, 0, -nx, t, 0, w, 0, 0, 0, hgt, b.tint[0], flags, b.emit, b.id);
		add(cx - h, top, cz + h, 2 * h, 0, -2 * h, 0, -1, 0, nx, 0, nx, t, 0, w, 0, 0, 0, hgt, b.tint[0], flags, b.emit, b.id);
	}

	private void boxes(LiveScene.Block b, int x, int y, int z) {
		for (LiveScene.Box box : b.boxes) {
			for (int face = 0; face < 6; face++) {
				if (box.tex[face] < 0) {
					continue;
				}
				if (onBoundary(box, face)) {
					int[] s = STEP[face];
					if (hides(b, x + s[0], y + s[1], z + s[2])) {
						continue;
					}
				}
				float[] emit = box.emissive ? (b.emit != null ? b.emit : new float[] {1, 1, 1}) : null;
				int flags = CUTOUT | (box.emissive ? EMISSIVE : 0);
				face(b, face, x, y, z, box.x0, box.y0, box.z0, box.x1, box.y1, box.z1, box.tex[face], box.uv[face], b.tint[face], flags, emit);
			}
		}
	}

	/** The game's model: its quads where the block stands, each hidden when a full neighbour covers its cull face. */
	private void model(LiveScene.Block b, int x, int y, int z) {
		for (LiveModels.Quad q : b.quads) {
			if (q.cull >= 0) {
				int[] s = STEP[q.cull];
				if (hides(b, x + s[0], y + s[1], z + s[2])) {
					continue;
				}
			}
			float[] g = q.g;
			int tint = q.tint >= 0 ? b.tint[0] : 0xFFFFFF;
			int flags = CUTOUT | (q.plane ? CROSS : 0) | (b.emit != null ? EMISSIVE : 0);
			add(x + g[0], y + g[1], z + g[2], g[3], g[4], g[5], g[6], g[7], g[8], g[9], g[10], g[11], q.tex, q.u0, q.us, q.ut, q.v0,
				q.vs, q.vt, tint, flags, b.emit, b.id);
		}
	}

	private static boolean onBoundary(LiveScene.Box box, int face) {
		return switch (face) {
			case LiveScene.DOWN -> box.y0 <= 0;
			case LiveScene.UP -> box.y1 >= 16;
			case LiveScene.NORTH -> box.z0 <= 0;
			case LiveScene.SOUTH -> box.z1 >= 16;
			case LiveScene.WEST -> box.x0 <= 0;
			default -> box.x1 >= 16;
		};
	}

	/** One face of the box (x0..x1 etc. in sixteenths) in block (bx, by, bz); uv null: from the box's position. */
	private void face(LiveScene.Block b, int face, int bx, int by, int bz, float x0, float y0, float z0, float x1, float y1, float z1,
		int tex, float[] uv, int tint, int flags, float[] emit) {
		float X0 = bx + x0 / 16;
		float Y0 = by + y0 / 16;
		float Z0 = bz + z0 / 16;
		float X1 = bx + x1 / 16;
		float Y1 = by + y1 / 16;
		float Z1 = bz + z1 / 16;
		float dx = X1 - X0;
		float dy = Y1 - Y0;
		float dz = Z1 - Z0;
		float u0;
		float v0;
		float u1;
		float v1;
		float ox;
		float oy;
		float oz;
		float e1x = 0;
		float e1y = 0;
		float e1z = 0;
		float e2x = 0;
		float e2y = 0;
		float e2z = 0;
		float nx = 0;
		float ny = 0;
		float nz = 0;
		switch (face) {
			case LiveScene.UP -> {
				ox = X0; oy = Y1; oz = Z0; e1x = dx; e2z = dz; ny = 1;
				u0 = x0; u1 = x1; v0 = z0; v1 = z1;
			}
			case LiveScene.DOWN -> {
				ox = X0; oy = Y0; oz = Z1; e1x = dx; e2z = -dz; ny = -1;
				u0 = x0; u1 = x1; v0 = 16 - z1; v1 = 16 - z0;
			}
			case LiveScene.NORTH -> {
				ox = X1; oy = Y1; oz = Z0; e1x = -dx; e2y = -dy; nz = -1;
				u0 = 16 - x1; u1 = 16 - x0; v0 = 16 - y1; v1 = 16 - y0;
			}
			case LiveScene.SOUTH -> {
				ox = X0; oy = Y1; oz = Z1; e1x = dx; e2y = -dy; nz = 1;
				u0 = x0; u1 = x1; v0 = 16 - y1; v1 = 16 - y0;
			}
			case LiveScene.WEST -> {
				ox = X0; oy = Y1; oz = Z0; e1z = dz; e2y = -dy; nx = -1;
				u0 = z0; u1 = z1; v0 = 16 - y1; v1 = 16 - y0;
			}
			default -> {
				ox = X1; oy = Y1; oz = Z1; e1z = -dz; e2y = -dy; nx = 1;
				u0 = 16 - z1; u1 = 16 - z0; v0 = 16 - y1; v1 = 16 - y0;
			}
		}
		if (uv != null) {
			u0 = uv[0];
			v0 = uv[1];
			u1 = uv[2];
			v1 = uv[3];
		}
		float tw = textures.width(tex) / 16.0F;
		float th = textures.height(tex) / 16.0F;
		add(ox, oy, oz, e1x, e1y, e1z, e2x, e2y, e2z, nx, ny, nz, tex, u0 * tw, (u1 - u0) * tw, 0, v0 * th, 0, (v1 - v0) * th, tint,
			flags | (emit != null ? EMISSIVE : 0), emit, b.id);
	}

	private void add(float ox, float oy, float oz, float e1x, float e1y, float e1z, float e2x, float e2y, float e2z, float nx, float ny,
		float nz, int tex, float u0, float us, float ut, float v0, float vs, float vt, int tint, int flags, float[] emit, int block) {
		if ((count + 1) * F > f.length) {
			f = Arrays.copyOf(f, f.length * 2);
			i = Arrays.copyOf(i, i.length * 2);
		}
		int p = count * F;
		f[p] = ox;
		f[p + 1] = oy;
		f[p + 2] = oz;
		f[p + 3] = e1x;
		f[p + 4] = e1y;
		f[p + 5] = e1z;
		f[p + 6] = e2x;
		f[p + 7] = e2y;
		f[p + 8] = e2z;
		f[p + 9] = nx;
		f[p + 10] = ny;
		f[p + 11] = nz;
		f[p + 12] = u0;
		f[p + 13] = us;
		f[p + 14] = ut;
		f[p + 15] = v0;
		f[p + 16] = vs;
		f[p + 17] = vt;
		if (emit != null) {
			f[p + 18] = emit[0];
			f[p + 19] = emit[1];
			f[p + 20] = emit[2];
		}
		int q = count * I;
		i[q] = tex;
		i[q + 1] = tint;
		i[q + 2] = flags;
		i[q + 4] = 0;
		i[q + 5] = 0;
		count++;
	}
}

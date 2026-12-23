package com.flintclient.client.backdrop.live;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.ArrayList;
import java.util.List;

/**
 * Bakes the scene's light once, into a small map per quad (4 × 4 texels on a whole face, fewer on small ones), read back
 * bilinearly when drawing: the sky's light where the sky can be seen (soft ambient occlusion in every corner and under every
 * tree), the moon's with its shadows, and each lantern's and the fire's, shadowed and falling off. Rays march the block grid
 * (leaves let some light through). The same directions everywhere, so the result is smooth, never noisy. Platform-free.
 */
public final class LiveLight {
	private static final int SKY_RAYS = 40;
	private static final float SKY_REACH = 9.0F;
	private static final float LIGHT_REACH = 18.0F;
	/** Within this of a lamp everything gets a little of its light, facing it or not (the bounce off the ground and walls). */
	private static final float FILL_REACH = 6.0F;
	/** The game's face shading by side: down, up, north, south, west, east, and a plant's crossed planes. */
	private static final float[] FACE_SHADE = {0.5F, 1.0F, 0.8F, 0.8F, 0.6F, 0.6F, 0.9F};

	private final LiveScene scene;
	private final LiveMesh mesh;
	private final LiveSky sky;
	/** Per face axis (the six), its cosine-weighted sky directions, and their sky light (rgb), fixed. */
	private final float[][] dirs = new float[7][];
	private final float[][] dirLight = new float[7][];

	private LiveLight(LiveScene scene, LiveMesh mesh, LiveSky sky) {
		this.scene = scene;
		this.mesh = mesh;
		this.sky = sky;
		float[][] normals = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}, {0, 1, 0}};
		for (int a = 0; a < 7; a++) {
			dirs[a] = hemisphere(normals[a], a == 6 ? 0.55F : 1.0F);
			dirLight[a] = new float[SKY_RAYS * 3];
			float[] c = new float[3];
			for (int k = 0; k < SKY_RAYS; k++) {
				sky.radiance(dirs[a][k * 3], dirs[a][k * 3 + 1], dirs[a][k * 3 + 2], c);
				dirLight[a][k * 3] = c[0];
				dirLight[a][k * 3 + 1] = c[1];
				dirLight[a][k * 3 + 2] = c[2];
			}
		}
		skyLevel = skyLevels(scene);
	}

	/** The game's sky light per cell (0..15): full down each open column, one less a block through leaves, then spreading
	 * sideways and down one less a step (so under an eave or a canopy it is a little dimmer, never black). */
	private final byte[] skyLevel;

	private static byte[] skyLevels(LiveScene scene) {
		int sx = scene.sx;
		int sy = scene.sy;
		int sz = scene.sz;
		byte[] lv = new byte[sx * sy * sz];
		byte[] kind = new byte[lv.length];
		int[][] buckets = new int[16][];
		int[] counts = new int[16];
		for (int k = 0; k < 16; k++) {
			buckets[k] = new int[1024];
		}
		for (int z = 0; z < sz; z++) {
			for (int x = 0; x < sx; x++) {
				int l = 15;
				for (int y = sy - 1; y >= 0; y--) {
					int i = (y * sz + z) * sx + x;
					int id = scene.raw(x, y, z);
					if (id != 0) {
						LiveScene.Block b = scene.palette.get(id);
						if (b.shape == LiveScene.LEAVES) {
							kind[i] = 1;
							l = Math.max(0, l - 1);
						} else if (b.shade >= 0.45F) {
							kind[i] = 2;
							l = 0;
						}
					}
					if (kind[i] != 2 && l > 0) {
						lv[i] = (byte) l;
						if (counts[l] == buckets[l].length) {
							buckets[l] = java.util.Arrays.copyOf(buckets[l], buckets[l].length * 2);
						}
						buckets[l][counts[l]++] = i;
					}
				}
			}
		}
		int plane = sx * sz;
		for (int l = 15; l >= 2; l--) {
			for (int n = 0; n < counts[l]; n++) {
				int i = buckets[l][n];
				if (lv[i] != l) {
					continue;
				}
				int x = i % sx;
				int z = (i / sx) % sz;
				int y = i / plane;
				for (int d = 0; d < 6; d++) {
					int nx = x + (d == 0 ? 1 : d == 1 ? -1 : 0);
					int ny = y + (d == 2 ? 1 : d == 3 ? -1 : 0);
					int nz = z + (d == 4 ? 1 : d == 5 ? -1 : 0);
					if (nx < 0 || ny < 0 || nz < 0 || nx >= sx || ny >= sy || nz >= sz) {
						continue;
					}
					int j = (ny * sz + nz) * sx + nx;
					if (kind[j] == 2) {
						continue;
					}
					int nl = l - 1 - kind[j];
					if (nl > lv[j]) {
						lv[j] = (byte) nl;
						if (counts[nl] == buckets[nl].length) {
							buckets[nl] = java.util.Arrays.copyOf(buckets[nl], buckets[nl].length * 2);
						}
						buckets[nl][counts[nl]++] = j;
					}
				}
			}
		}
		return lv;
	}

	/** The sky light at a point, as the game's brightness (0..1), smoothed over the open cells round it. */
	private float skyAt(float px, float py, float pz) {
		int sx = scene.sx;
		int sy = scene.sy;
		int sz = scene.sz;
		float fx = px - 0.5F;
		float fy = py - 0.5F;
		float fz = pz - 0.5F;
		int x0 = (int) Math.floor(fx);
		int y0 = (int) Math.floor(fy);
		int z0 = (int) Math.floor(fz);
		float ax = fx - x0;
		float ay = fy - y0;
		float az = fz - z0;
		float sum = 0;
		float wsum = 0;
		for (int c = 0; c < 8; c++) {
			int x = x0 + (c & 1);
			int y = y0 + ((c >> 1) & 1);
			int z = z0 + ((c >> 2) & 1);
			float w = ((c & 1) == 0 ? 1 - ax : ax) * (((c >> 1) & 1) == 0 ? 1 - ay : ay) * (((c >> 2) & 1) == 0 ? 1 - az : az);
			if (w <= 0) {
				continue;
			}
			int l;
			if (x < 0 || y < 0 || z < 0 || x >= sx || z >= sz) {
				l = 15;
			} else if (y >= sy) {
				l = 15;
			} else {
				int id = scene.raw(x, y, z);
				if (id != 0 && scene.palette.get(id).shape != LiveScene.LEAVES && scene.palette.get(id).shade >= 0.45F) {
					// Inside a solid block: not a place light is measured (the game averages only the open cells).
					continue;
				}
				l = skyLevel[(y * sz + z) * sx + x];
			}
			float f = l / 15.0F;
			sum += w * f / (4 - 3 * f);
			wsum += w;
		}
		return wsum <= 0 ? 0 : sum / wsum;
	}

	/** Bakes {@code mesh}'s light on {@code pool}; returns when done. */
	public static void bake(LiveScene scene, LiveMesh mesh, LiveSky sky, ExecutorService pool, int threads) throws Exception {
		LiveLight l = new LiveLight(scene, mesh, sky);
		// Lightmap sizes and offsets first.
		int total = 0;
		for (int q = 0; q < mesh.count; q++) {
			int p = q * LiveMesh.F;
			float a = area(mesh.f, p);
			int flags = mesh.i[q * LiveMesh.I + 2];
			int ns = mesh.i[q * LiveMesh.I + 4];
			int nt = mesh.i[q * LiveMesh.I + 5];
			if (ns == 0) {
				int n = a >= 0.45F ? 4 : a >= 0.08F ? 2 : 1;
				ns = n;
				nt = n;
				mesh.i[q * LiveMesh.I + 4] = ns;
				mesh.i[q * LiveMesh.I + 5] = nt;
			}
			mesh.i[q * LiveMesh.I + 3] = total;
			total += ns * nt * 3;
		}
		mesh.light = new float[total];
		AtomicInteger next = new AtomicInteger();
		List<Future<?>> jobs = new ArrayList<>();
		for (int t = 0; t < threads; t++) {
			jobs.add(pool.submit(() -> {
				float[] tmp = new float[3];
				int q;
				while ((q = next.getAndAdd(64)) < mesh.count) {
					int end = Math.min(mesh.count, q + 64);
					for (int k = q; k < end; k++) {
						l.quad(k, tmp);
					}
				}
			}));
		}
		for (Future<?> f : jobs) {
			f.get();
		}
	}

	static float area(float[] f, int p) {
		float cx = f[p + 4] * f[p + 8] - f[p + 5] * f[p + 7];
		float cy = f[p + 5] * f[p + 6] - f[p + 3] * f[p + 8];
		float cz = f[p + 3] * f[p + 7] - f[p + 4] * f[p + 6];
		return (float) Math.sqrt(cx * cx + cy * cy + cz * cz);
	}

	private void quad(int q, float[] tmp) {
		float[] f = mesh.f;
		int p = q * LiveMesh.F;
		int flags = mesh.i[q * LiveMesh.I + 2];
		int off = mesh.i[q * LiveMesh.I + 3];
		int ns = mesh.i[q * LiveMesh.I + 4];
		int nt = mesh.i[q * LiveMesh.I + 5];
		float[] out = mesh.light;
		boolean cross = (flags & LiveMesh.CROSS) != 0;
		float nx = f[p + 9];
		float ny = f[p + 10];
		float nz = f[p + 11];
		int axis = cross ? 6 : axisOf(nx, ny, nz);
		// A lamp's own faces: the game draws its block at full light, not lit by itself from a hand's width away.
		boolean selfLit = (flags & LiveMesh.EMISSIVE) != 0;
		int qcx = (int) Math.floor(f[p] + 0.5F * f[p + 3] + 0.5F * f[p + 6] - nx * 0.01F);
		int qcy = (int) Math.floor(f[p + 1] + 0.5F * f[p + 4] + 0.5F * f[p + 7] - ny * 0.01F);
		int qcz = (int) Math.floor(f[p + 2] + 0.5F * f[p + 5] + 0.5F * f[p + 8] - nz * 0.01F);
		for (int b = 0; b < nt; b++) {
			for (int a = 0; a < ns; a++) {
				float s = (a + 0.5F) / ns;
				float t = (b + 0.5F) / nt;
				float px = f[p] + s * f[p + 3] + t * f[p + 6];
				float py = f[p + 1] + s * f[p + 4] + t * f[p + 7];
				float pz = f[p + 2] + s * f[p + 5] + t * f[p + 8];
				if (!cross) {
					px += nx * 0.02F;
					py += ny * 0.02F;
					pz += nz * 0.02F;
				} else {
					py += 0.05F;
				}
				// Sky: as the game lights a face, by the sky over the space in front of it (how much of the sky above can be seen
				// from there: open ground full, under trees and eaves less), shaded by the face's side as the game shades it.
				// Never black under the sky.
				float[] d = dirs[1];
				float ox = cross ? px : px + nx * 0.46F;
				float oy = cross ? py : py + ny * 0.46F;
				float oz = cross ? pz : pz + nz * 0.46F;
				float seen = 0;
				for (int k = 0; k < SKY_RAYS; k++) {
					seen += march(ox, oy, oz, d[k * 3], d[k * 3 + 1], d[k * 3 + 2], SKY_REACH);
				}
				float open = seen / SKY_RAYS;
				// The game's sky light in the space before the face (spreads under eaves and canopies), softened by how
				// enclosed the spot is (corners, under trees).
				float level = skyAt(ox, oy, oz);
				float sk = FACE_SHADE[axis] * level * (0.55F + 0.45F * open);
				float r = sky.skyLight[0] * sk;
				float g = sky.skyLight[1] * sk;
				float bl = sky.skyLight[2] * sk;
				// Moon.
				float[] m = sky.moon;
				float ndl = cross ? 0.55F : nx * m[0] + ny * m[1] + nz * m[2];
				if (ndl > 0) {
					float tr = march(px, py, pz, m[0], m[1], m[2], 60);
					r += sky.moonLight[0] * ndl * tr;
					g += sky.moonLight[1] * ndl * tr;
					bl += sky.moonLight[2] * ndl * tr;
				}
				// The ember horizon's low light, on what faces it.
				float[] gd = sky.emberDir;
				float ndg = cross ? 0.3F : nx * gd[0] + ny * gd[1] + nz * gd[2];
				// The valley floor sits in the far ridges' shadow; only what stands high (the mountains) keeps the glow.
				ndg *= Math.min(1, Math.max(0.08F, (py - 28) / 14));
				if (ndg > 0) {
					float tr = march(px, py, pz, gd[0], gd[1], gd[2], 90);
					r += sky.emberLight[0] * ndg * tr;
					g += sky.emberLight[1] * ndg * tr;
					bl += sky.emberLight[2] * ndg * tr;
				}
				// Lanterns, the fire, the windows.
				float[] ls = mesh.lights;
				for (int k = 0; k < mesh.lightCount; k++) {
					if (selfLit && (int) Math.floor(ls[k * 6]) == qcx && (int) Math.floor(ls[k * 6 + 1]) == qcy
						&& (int) Math.floor(ls[k * 6 + 2]) == qcz) {
						continue;
					}
					float lx = ls[k * 6] - px;
					float ly = ls[k * 6 + 1] - py;
					float lz = ls[k * 6 + 2] - pz;
					float dd = lx * lx + ly * ly + lz * lz;
					if (dd > LIGHT_REACH * LIGHT_REACH) {
						continue;
					}
					float dist = (float) Math.sqrt(dd);
					float ix = lx / dist;
					float iy = ly / dist;
					float iz = lz / dist;
					if (dist < FILL_REACH) {
						float fk = 1 - dist / FILL_REACH;
						fk = fk * fk * 0.08F;
						r += ls[k * 6 + 3] * fk;
						g += ls[k * 6 + 4] * fk;
						bl += ls[k * 6 + 5] * fk;
					}
					float nl = cross ? 0.75F : nx * ix + ny * iy + nz * iz;
					if (nl <= 0) {
						continue;
					}
					float tr = dist < 0.9F ? 1 : march(px, py, pz, ix, iy, iz, dist - 0.55F);
					if (tr <= 0.01F) {
						continue;
					}
					float fall = dist / LIGHT_REACH;
					fall = 1 - fall * fall * fall * fall;
					float at = nl * tr * fall * fall / (1 + dd * 1.0F);
					r += ls[k * 6 + 3] * at;
					g += ls[k * 6 + 4] * at;
					bl += ls[k * 6 + 5] * at;
				}
				if (selfLit) {
					r = Math.max(r, 0.9F);
					g = Math.max(g, 0.84F);
					bl = Math.max(bl, 0.72F);
				}
				int o = off + (b * ns + a) * 3;
				out[o] = r;
				out[o + 1] = g;
				out[o + 2] = bl;
			}
		}
	}

	private static int axisOf(float nx, float ny, float nz) {
		if (ny < -0.5F) {
			return 0;
		}
		if (ny > 0.5F) {
			return 1;
		}
		if (nz < -0.5F) {
			return 2;
		}
		if (nz > 0.5F) {
			return 3;
		}
		return nx < 0 ? 4 : 5;
	}

	/** How much light gets from (px, py, pz) along the unit direction for {@code reach} blocks (1 clear, 0 blocked). */
	float march(float px, float py, float pz, float dx, float dy, float dz, float reach) {
		int x = (int) Math.floor(px);
		int y = (int) Math.floor(py);
		int z = (int) Math.floor(pz);
		int stepX = dx > 0 ? 1 : -1;
		int stepY = dy > 0 ? 1 : -1;
		int stepZ = dz > 0 ? 1 : -1;
		float tdx = dx == 0 ? Float.MAX_VALUE : Math.abs(1 / dx);
		float tdy = dy == 0 ? Float.MAX_VALUE : Math.abs(1 / dy);
		float tdz = dz == 0 ? Float.MAX_VALUE : Math.abs(1 / dz);
		float tmx = dx == 0 ? Float.MAX_VALUE : ((dx > 0 ? x + 1 - px : px - x) * tdx);
		float tmy = dy == 0 ? Float.MAX_VALUE : ((dy > 0 ? y + 1 - py : py - y) * tdy);
		float tmz = dz == 0 ? Float.MAX_VALUE : ((dz > 0 ? z + 1 - pz : pz - z) * tdz);
		float tr = 1;
		int sx = scene.sx;
		int sy = scene.sy;
		int sz = scene.sz;
		while (true) {
			float t;
			if (tmx < tmy && tmx < tmz) {
				t = tmx;
				x += stepX;
				tmx += tdx;
			} else if (tmy < tmz) {
				t = tmy;
				y += stepY;
				tmy += tdy;
			} else {
				t = tmz;
				z += stepZ;
				tmz += tdz;
			}
			if (t > reach) {
				return tr;
			}
			if (x < 0 || y < 0 || z < 0 || x >= sx || y >= sy || z >= sz) {
				// Past the scene's edge: open sky above the ground, ground below it.
				return y < 0 ? 0 : tr;
			}
			int id = scene.raw(x, y, z);
			if (id != 0) {
				float shade = scene.palette.get(id).shade;
				if (shade > 0) {
					tr *= 1 - shade;
					if (tr < 0.02F) {
						return 0;
					}
				}
			}
		}
	}

	/** {@link #SKY_RAYS} cosine-weighted directions round {@code n} (a golden spiral, the same every time). */
	private static float[] hemisphere(float[] n, float spread) {
		float[] out = new float[SKY_RAYS * 3];
		// A basis round n.
		float[] tA = Math.abs(n[1]) < 0.9F ? cross(n, new float[] {0, 1, 0}) : cross(n, new float[] {1, 0, 0});
		normalise(tA);
		float[] tB = cross(n, tA);
		double golden = Math.PI * (3 - Math.sqrt(5));
		for (int k = 0; k < SKY_RAYS; k++) {
			double u = (k + 0.5) / SKY_RAYS;
			double rad = Math.sqrt(u) * spread;
			double phi = k * golden;
			double lx = rad * Math.cos(phi);
			double ly = rad * Math.sin(phi);
			double lz = Math.sqrt(Math.max(0, 1 - lx * lx - ly * ly));
			float dx = (float) (tA[0] * lx + tB[0] * ly + n[0] * lz);
			float dy = (float) (tA[1] * lx + tB[1] * ly + n[1] * lz);
			float dz = (float) (tA[2] * lx + tB[2] * ly + n[2] * lz);
			float l = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
			out[k * 3] = dx / l;
			out[k * 3 + 1] = dy / l;
			out[k * 3 + 2] = dz / l;
		}
		return out;
	}

	private static float[] cross(float[] a, float[] b) {
		return new float[] {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
	}

	private static void normalise(float[] v) {
		float l = (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
		v[0] /= l;
		v[1] /= l;
		v[2] /= l;
	}
}

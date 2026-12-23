package com.flintclient.client.backdrop.live;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;

/**
 * The block textures the live scene is drawn with, read from the game's own jar (Minecraft's textures, never shipped by
 * Flint): each one as ARGB with its mip levels, by an id the mesh refers to. A texture is found by its first existing name
 * among candidates (the 26.x / 1.13+ "block/" names first, then 1.8.9's "blocks/" names), so the same scene reads each
 * version's own art. An animated strip keeps its first frame. A texture no version has is a flat colour (never a crash).
 * Platform-free and pure: built once on a worker.
 */
public final class LiveTextures {
	/** Reads a resource of the game jar ({@code assets/minecraft/...}); null when it doesn't exist. */
	public interface Source {
		InputStream open(String path) throws IOException;
	}

	final List<int[][]> levels = new ArrayList<>();
	final List<int[]> sizes = new ArrayList<>();
	final Map<String, Integer> byKey = new HashMap<>();
	/** The lookups none of whose names this game has (drawn flat grey): what a fallback still lacks. */
	public final List<String> missing = new ArrayList<>();
	/**
	 * What the scene wears in place of what it was made with: a lookup this game has only in the old (pre-1.13) texture
	 * set, or not at all, and the stand-ins the scene builds itself ({@link #standIn}). Empty: this game's own textures
	 * cover the scene, and the full ones are never fetched.
	 */
	public final List<String> standIns = new ArrayList<>();
	private final Source source;

	public LiveTextures(Source source) {
		this.source = source;
	}

	/** Where the textures are read from (the block models are read from the same game). */
	Source source() {
		return source;
	}

	/** The id of the first of {@code names} the game has (each a path under textures/, without .png); a flat grey if none. */
	public int id(String... names) {
		String key = String.join("|", names);
		Integer known = byKey.get(key);
		if (known != null) {
			return known;
		}
		int[] argb = null;
		int w = 0;
		int h = 0;
		for (String name : names) {
			BufferedImage image = read("assets/minecraft/textures/" + name + ".png");
			if (image != null) {
				w = image.getWidth();
				h = Math.min(image.getHeight(), w);
				argb = image.getRGB(0, 0, w, h, null, 0, w);
				if (name.startsWith("blocks/") || name.startsWith("items/")) {
					standIn(key);
				}
				break;
			}
		}
		if (argb == null) {
			missing.add(key);
			standIn(key);
			w = 16;
			h = 16;
			argb = new int[w * h];
			java.util.Arrays.fill(argb, 0xFF6E6E6E);
		}
		int id = add(argb, w, h);
		byKey.put(key, id);
		return id;
	}

	/** Notes something the scene shows in a stand-in's look (a model the game lacks, an old pre-tinted texture). */
	public void standIn(String what) {
		if (!standIns.contains(what)) {
			standIns.add(what);
		}
	}

	/** Whether this game's own textures and models cover the scene as it was made (nothing to fetch). */
	public boolean coversScene() {
		return standIns.isEmpty();
	}

	/** A texture Flint makes itself (a flat colour or a pattern), w × h ARGB. */
	public int add(int[] argb, int w, int h) {
		levels.add(mips(argb, w, h));
		sizes.add(new int[] {w, h});
		return levels.size() - 1;
	}

	/**
	 * A grey copy of {@code id} (its luminance, scaled so the opaque texels average {@code mean}, 0..1), alpha kept: an old
	 * game's pre-coloured texture (1.8.9's blue water) made like the newer grey one, which the scene then tints.
	 */
	public int greyed(int id, float mean) {
		int[] base = levels.get(id)[0];
		double sum = 0;
		int n = 0;
		float[] l = new float[base.length];
		for (int i = 0; i < base.length; i++) {
			int c = base[i];
			l[i] = (0.299F * (c >> 16 & 255) + 0.587F * (c >> 8 & 255) + 0.114F * (c & 255)) / 255.0F;
			if ((c >>> 24) > 0) {
				sum += l[i];
				n++;
			}
		}
		float k = n == 0 || sum <= 0 ? 1.0F : (float) (mean / (sum / n));
		int[] out = new int[base.length];
		for (int i = 0; i < base.length; i++) {
			int v = Math.min(255, Math.round(l[i] * k * 255.0F));
			out[i] = (base[i] & 0xFF000000) | v << 16 | v << 8 | v;
		}
		int[] size = sizes.get(id);
		return add(out, size[0], size[1]);
	}

	/** A copy of {@code id} with every transparent texel filled by {@code fill} (dense leaves, as Minecraft's fast leaves). */
	public int filled(int id, int fill) {
		int[] base = levels.get(id)[0];
		int[] out = base.clone();
		if (fill == 0) {
			// The texture's own average, a little darker: the gaps read as depth in the leaves, not as holes.
			int avg = average(id);
			fill = 0xFF000000 | (int) (((avg >> 16) & 255) * 0.62F) << 16 | (int) (((avg >> 8) & 255) * 0.62F) << 8 | (int) ((avg & 255) * 0.62F);
		}
		for (int i = 0; i < out.length; i++) {
			if ((out[i] >>> 24) < 128) {
				out[i] = fill;
			}
		}
		int[] size = sizes.get(id);
		return add(out, size[0], size[1]);
	}

	/** Whether the game has a texture by this name (under textures/, without .png). */
	public boolean exists(String name) {
		try (InputStream in = source.open("assets/minecraft/textures/" + name + ".png")) {
			return in != null;
		} catch (IOException | RuntimeException e) {
			return false;
		}
	}

	public int width(int id) {
		return sizes.get(id)[0];
	}

	public int height(int id) {
		return sizes.get(id)[1];
	}

	/** The average colour of a texture's opaque texels (ARGB): what it reads as from far away. */
	public int average(int id) {
		int[] px = levels.get(id)[0];
		long r = 0;
		long g = 0;
		long b = 0;
		long n = 0;
		for (int p : px) {
			if ((p >>> 24) >= 128) {
				r += (p >> 16) & 255;
				g += (p >> 8) & 255;
				b += p & 255;
				n++;
			}
		}
		if (n == 0) {
			return 0xFF808080;
		}
		return 0xFF000000 | (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
	}

	private BufferedImage read(String path) {
		try (InputStream in = source.open(path)) {
			if (in == null) {
				return null;
			}
			return ImageIO.read(in);
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	/** Level 0 and every half down to 1 texel; alpha-weighted averages, so cut-out edges don't darken far away. */
	static int[][] mips(int[] argb, int w, int h) {
		List<int[]> out = new ArrayList<>();
		out.add(argb);
		int cw = w;
		int ch = h;
		int[] cur = argb;
		while (cw > 1 && ch > 1 && out.size() < 6) {
			int nw = cw / 2;
			int nh = ch / 2;
			int[] next = new int[nw * nh];
			for (int y = 0; y < nh; y++) {
				for (int x = 0; x < nw; x++) {
					int a = 0;
					int r = 0;
					int g = 0;
					int b = 0;
					for (int dy = 0; dy < 2; dy++) {
						for (int dx = 0; dx < 2; dx++) {
							int p = cur[(y * 2 + dy) * cw + x * 2 + dx];
							int pa = p >>> 24;
							a += pa;
							r += ((p >> 16) & 255) * pa;
							g += ((p >> 8) & 255) * pa;
							b += (p & 255) * pa;
						}
					}
					if (a == 0) {
						next[y * nw + x] = 0;
					} else {
						next[y * nw + x] = (a / 4) << 24 | (r / a) << 16 | (g / a) << 8 | (b / a);
					}
				}
			}
			out.add(next);
			cur = next;
			cw = nw;
			ch = nh;
		}
		return out.toArray(new int[0][]);
	}
}

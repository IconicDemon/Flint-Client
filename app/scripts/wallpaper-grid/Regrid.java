import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;
import javax.imageio.ImageIO;

/**
 * The in-game menu wallpapers at their pixel-art grid: each 3840 x 2160 original becomes a 640 x 360 lossless PNG (one cell per
 * 6 x 6 source block) that the game enlarges by a whole factor, nearest-neighbour (x3 at 1080p, x4 at 1440p, x6 at 2160p).
 *
 *   java -Xmx3g -cp <classes> Regrid <originals dir> <out dir> [block=6] [name prefix]   (javac Png.java Regrid.java first)
 *   flags: -Dsmooth=2 (passes of flat-cell smoothing; the shipped set uses 2)
 *
 * The originals are not clean upscales: every adjacent pixel pair differs (1 px grain), shape edges are soft over 2-4 px, and
 * layers sit at different sub-block offsets. So, per image:
 *  1. a 5 x 5 median removes the grain and anything under 3 px;
 *  2. each 6 x 6 cell splits into two colours (k-means, k = 2); a cell whose colours are close is one flat region (its median),
 *     otherwise it takes the one of the two nearer the mean of its middle 2 x 2 pixels (shapes rasterised by cell centre, never
 *     blended; a mean, not a vote, so every cell along a straight soft edge decides alike and a rectangle stays a rectangle);
 *  3. an edge cell takes the pure colour of its closest flat neighbour (no in-between anti-aliasing shade);
 *  4. flat cells are smoothed with their like neighbours (the grain left in their medians), so a sky is one even gradient;
 *  5. features of one block or less (stars, lit windows) are found as blobs against a median that erased them, wiped from every
 *     cell they touched and stamped once, crisp, into the cell holding their centre, in their core colour weighted by area;
 *     a blob whose surroundings share its colour is part of a larger shape (a corner the median rounded off) and is left alone;
 *  6. edge consistency: a lone cell sticking out of, or missing from, a straight or staircase edge or a streak takes the colour
 *     its edge neighbours agree on, when at least 30 % of the cell is that colour in the art (no stray bumps or notches);
 *  7. light glows as block gradients: cells up to 3 out from a light (a lit window, a lantern, the moon) that the art lights are
 *     lightened towards it in quarter steps, and a rim light finer than a cell becomes a one-cell band (lighten-only).
 * Reports per image: the share of 1080p pixels (the original's exact 2 x 2 box) the result at x3 matches within 40 (sum of
 * RGB differences), the mean difference, and the file size. Png.java writes the smallest of every PNG row filter and two
 * deflate strategies.
 */
public class Regrid {
	/** Sum-of-RGB distance above which a cell holds two colours. */
	static final double SPLIT = Double.parseDouble(System.getProperty("split", "24"));
	static final double SAME = 30;
	static final boolean GLOW = !Boolean.getBoolean("noglow");
	static final int LIGHT = Integer.getInteger("light", 160);
	static final int RIM = Integer.getInteger("rim", 60);
	static final boolean RESCUE = Boolean.getBoolean("rescue");
	static final double STAR = Double.parseDouble(System.getProperty("star", "60"));
	static final int SMOOTH = Integer.getInteger("smooth", 2);
	static final double LIKE = Double.parseDouble(System.getProperty("like", "9"));
	/** Sum-of-RGB distance within which an edge cell takes a flat neighbour's colour. */
	static final double ADOPT = Double.parseDouble(System.getProperty("adopt", "70"));

	public static void main(String[] a) throws Exception {
		File[] files = new File(a[0]).listFiles((d, n) -> n.endsWith(".png"));
		Arrays.sort(files);
		File out = new File(a[1]);
		out.mkdirs();
		int b = a.length > 2 ? Integer.parseInt(a[2]) : 6;
		String only = a.length > 3 ? a[3] : null;
		for (File f : files) {
			if (only != null && !f.getName().startsWith(only)) continue;
			BufferedImage img = ImageIO.read(f);
			int w = img.getWidth(), h = img.getHeight();
			int[] raw = img.getRGB(0, 0, w, h, null, 0, w);
			int[] px = median5(raw, w, h);
			int gw = w / b, gh = h / b;
			int[] major = new int[gw * gh], minor = new int[gw * gh], minorN = new int[gw * gh];
			int[] cell = new int[b * b];
			int splits = 0, ties = 0;
			for (int gy = 0; gy < gh; gy++) for (int gx = 0; gx < gw; gx++) {
				for (int j = 0; j < b; j++) for (int i = 0; i < b; i++) cell[j * b + i] = px[(gy * b + j) * w + gx * b + i];
				int[] r = split(cell, b);
				int k = gy * gw + gx;
				major[k] = r[0];
				minor[k] = r[1];
				minorN[k] = r[2];
				if (r[2] > 0) splits++;
				ties += r[3];
			}
			int[] grid = major.clone();
			int rescued = 0;
			for (int gy = 0; gy < gh; gy++) for (int gx = 0; gx < gw; gx++) {
				int k = gy * gw + gx;
				int n = minorN[k];
				if (!RESCUE || n * 4 < b * b) continue; // under a quarter of the cell: anti-aliasing or noise, not a feature here
				int c = minor[k];
				boolean shown = false, beaten = false;
				for (int dy = -1; dy <= 1 && !shown; dy++) for (int dx = -1; dx <= 1; dx++) {
					int x = gx + dx, y = gy + dy;
					if ((dx == 0 && dy == 0) || x < 0 || y < 0 || x >= gw || y >= gh) continue;
					int q = y * gw + x;
					if (dist(major[q], c) < SAME) { shown = true; break; }
					int dirMine = lum(c) - lum(major[k]), dirThem = lum(major[q]) - lum(major[k]);
					if (Integer.signum(dirMine) == Integer.signum(dirThem) && Math.abs(dirThem) * 2 >= Math.abs(dirMine)) { shown = true; break; }
					if (minorN[q] > 0 && dist(minor[q], c) < SAME && (minorN[q] > n || (minorN[q] == n && q < k))) beaten = true;
				}
				if (!shown && !beaten) { grid[k] = c; rescued++; }
			}
			// An edge cell takes the pure colour of the closest-matching flat neighbour: no in-between anti-aliasing shade on a block edge.
			int[] pure = grid.clone();
			int adopted = 0;
			for (int gy = 0; gy < gh; gy++) for (int gx = 0; gx < gw; gx++) {
				int k = gy * gw + gx;
				if (minorN[k] == 0) continue;
				int best = -1; double bd = ADOPT;
				for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
					int x = gx + dx, y = gy + dy;
					if ((dx == 0 && dy == 0) || x < 0 || y < 0 || x >= gw || y >= gh) continue;
					int q = y * gw + x;
					if (minorN[q] != 0) continue;
					double dd = dist(grid[q], grid[k]);
					if (dd < bd) { bd = dd; best = q; }
				}
				if (best >= 0) { pure[k] = grid[best]; adopted++; }
			}
			grid = pure;
			// Flat cells: the grain left in their medians smoothed away (each the mean of its like flat neighbours), so a sky is one even gradient.
			for (int pass = 0; pass < SMOOTH; pass++) {
				int[] even = grid.clone();
				for (int gy = 0; gy < gh; gy++) for (int gx = 0; gx < gw; gx++) {
					int k = gy * gw + gx;
					if (minorN[k] != 0) continue;
					int sr = 0, sg = 0, sb = 0, n = 0;
					for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
						int x = gx + dx, y = gy + dy;
						if (x < 0 || y < 0 || x >= gw || y >= gh) continue;
						int q = y * gw + x;
						if (minorN[q] != 0 || dist(grid[q], grid[k]) > LIKE) continue;
						sr += grid[q] >> 16 & 255; sg += grid[q] >> 8 & 255; sb += grid[q] & 255; n++;
					}
					even[k] = (sr + n / 2) / n << 16 | (sg + n / 2) / n << 8 | (sb + n / 2) / n;
				}
				grid = even;
			}
			BufferedImage g = new BufferedImage(gw, gh, BufferedImage.TYPE_INT_RGB);
			g.setRGB(0, 0, gw, gh, grid, 0, gw);
			String name = f.getName();
			boolean[] stamped = new boolean[gw * gh];
			int stars = blobs(raw, w, h, b, grid, gw, gh, stamped);
			int tidied = tidy(grid, px, w, b, gw, gh, stamped);
			int glowed = GLOW ? glow(grid, px, w, b, gw, gh, stamped) : 0;
			Png.write(grid, gw, gh, new File(out, name));
			// Fidelity at 1080p: the original's 2x2 box vs the grid at x(b/2).
			int hw = w / 2, hh = h / 2, s = b / 2;
			long close = 0; double err = 0;
			for (int y = 0; y < hh; y++) for (int x = 0; x < hw; x++) {
				int o = avg(raw[(2*y)*w+2*x], raw[(2*y)*w+2*x+1], raw[(2*y+1)*w+2*x], raw[(2*y+1)*w+2*x+1]);
				int q = grid[(y / s) * gw + x / s];
				double d = dist(o, q);
				err += d;
				if (d < 40) close++;
			}
			System.out.printf("%s tidied=%d glowed=%d stars=%d grid=%dx%d block=%d twoColourCells=%.1f%% ties=%d rescued=%d within40=%.2f%% meanErr=%.1f size=%d%n",
				name, tidied, glowed, stars, gw, gh, b, 100.0 * splits / (gw * gh), ties, rescued, 100.0 * close / ((long) hw * hh), err / ((long) hw * hh), new File(out, name).length());
		}
	}

	static int avg(int a, int b, int c, int d) {
		int r = ((a>>16&255)+(b>>16&255)+(c>>16&255)+(d>>16&255)+2)/4, g = ((a>>8&255)+(b>>8&255)+(c>>8&255)+(d>>8&255)+2)/4, bl = ((a&255)+(b&255)+(c&255)+(d&255)+2)/4;
		return r << 16 | g << 8 | bl;
	}

	static double dist(int a, int b) { return Math.abs((a>>16&255)-(b>>16&255)) + Math.abs((a>>8&255)-(b>>8&255)) + Math.abs((a&255)-(b&255)); }

	/** {majorColour, minorColour, minorCount (0 = one region), tie(0/1)} */
	static int[] split(int[] cell, int b) {
		int n = cell.length;
		// init: darkest and brightest
		int lo = 0, hi = 0;
		for (int i = 1; i < n; i++) { if (lum(cell[i]) < lum(cell[lo])) lo = i; if (lum(cell[i]) > lum(cell[hi])) hi = i; }
		double[] c0 = rgb(cell[lo]), c1 = rgb(cell[hi]);
		boolean[] in1 = new boolean[n];
		for (int it = 0; it < 6; it++) {
			double[] s0 = new double[3], s1 = new double[3]; int n0 = 0, n1 = 0;
			for (int i = 0; i < n; i++) {
				double[] p = rgb(cell[i]);
				in1[i] = d(p, c1) < d(p, c0);
				if (in1[i]) { add(s1, p); n1++; } else { add(s0, p); n0++; }
			}
			if (n0 > 0) c0 = div(s0, n0);
			if (n1 > 0) c1 = div(s1, n1);
		}
		int n1 = 0; for (boolean v : in1) if (v) n1++;
		int n0 = n - n1;
		if (n0 == 0 || n1 == 0 || d(c0, c1) < SPLIT) return new int[] { median(cell, null, false), 0, 0, 0 };
		int m0 = median(cell, in1, false), m1 = median(cell, in1, true);
		// The colour at the cell's centre (its 2x2 middle pixels, a tie going to the top-left one): shapes rasterised by pixel centre.
		int c = (b / 2 - 1) * b + (b / 2 - 1);
		// The mean of the middle 2 x 2 against the two colours (not a vote of its pixels, which noise flips row by row on a
		// soft edge through the centre): every cell along a straight edge decides the same way, so a rectangle stays one.
		double[] mid = div(new double[] { 0, 0, 0 }, 1);
		for (int p : new int[] { c, c + 1, c + b, c + b + 1 }) add(mid, rgb(cell[p]));
		mid = div(mid, 4);
		int tie = 0;
		boolean oneMajor = d(mid, c1) < d(mid, c0);
		return oneMajor ? new int[] { m1, m0, n0, tie } : new int[] { m0, m1, n1, tie };
	}

	static int median(int[] cell, boolean[] sel, boolean want) {
		int[] r = new int[cell.length], g = new int[cell.length], bl = new int[cell.length];
		int m = 0;
		for (int i = 0; i < cell.length; i++) {
			if (sel != null && sel[i] != want) continue;
			r[m] = cell[i] >> 16 & 255; g[m] = cell[i] >> 8 & 255; bl[m] = cell[i] & 255; m++;
		}
		Arrays.sort(r, 0, m); Arrays.sort(g, 0, m); Arrays.sort(bl, 0, m);
		int k = m / 2;
		int rr = m % 2 == 1 ? r[k] : (r[k - 1] + r[k] + 1) / 2, gg = m % 2 == 1 ? g[k] : (g[k - 1] + g[k] + 1) / 2, bb = m % 2 == 1 ? bl[k] : (bl[k - 1] + bl[k] + 1) / 2;
		return rr << 16 | gg << 8 | bb;
	}

	static int lum(int c) { return 2 * (c >> 16 & 255) + 5 * (c >> 8 & 255) + (c & 255); }
	static double[] rgb(int c) { return new double[] { c >> 16 & 255, c >> 8 & 255, c & 255 }; }
	static double d(double[] a, double[] b) { return Math.abs(a[0]-b[0]) + Math.abs(a[1]-b[1]) + Math.abs(a[2]-b[2]); }
	static void add(double[] s, double[] p) { s[0] += p[0]; s[1] += p[1]; s[2] += p[2]; }
	static double[] div(double[] s, int n) { return new double[] { s[0]/n, s[1]/n, s[2]/n }; }

	/** Per-channel 5x5 median: removes the 1 px grain, the 1-2 px anti-aliased rims and outlines finer than the grid; shapes of 3 px and more keep their edges. */
	static int[] median5(int[] px, int w, int h) {
		int[] out = new int[w * h];
		java.util.stream.IntStream.range(0, h).parallel().forEach(y -> {
			int[] r = new int[25], g = new int[25], b = new int[25];
			for (int x = 0; x < w; x++) {
				int n = 0;
				for (int dy = -2; dy <= 2; dy++) for (int dx = -2; dx <= 2; dx++) {
					int c = px[Math.clamp(y + dy, 0, h - 1) * w + Math.clamp(x + dx, 0, w - 1)];
					r[n] = c >> 16 & 255; g[n] = c >> 8 & 255; b[n] = c & 255; n++;
				}
				Arrays.sort(r); Arrays.sort(g); Arrays.sort(b);
				out[y * w + x] = r[12] << 16 | g[12] << 8 | b[12];
			}
		});
		return out;
	}

	/**
	 * Features of one grid block or less (a star, a lit window, a speck): found as blobs that stand out from a median that has
	 * erased them (at half size, 5 x 5, i.e. 10 source pixels), wiped from the cells they touched (back to that median: no
	 * doubled or smeared star) and stamped once into the cell holding their centre, in their core colour, weighted by their area.
	 */
	static int blobs(int[] raw, int w, int h, int b, int[] grid, int gw, int gh, boolean[] stamped) {
		int hw = w / 2, hh = h / 2;
		int[] half = new int[hw * hh];
		for (int y = 0; y < hh; y++) for (int x = 0; x < hw; x++) half[y * hw + x] = avg(raw[2*y*w+2*x], raw[2*y*w+2*x+1], raw[(2*y+1)*w+2*x], raw[(2*y+1)*w+2*x+1]);
		int[] bg = median5(half, hw, hh);
		boolean[] on = new boolean[hw * hh];
		for (int i = 0; i < on.length; i++) on[i] = dist(half[i], bg[i]) > STAR;
		int[] label = new int[hw * hh];
		int[] stack = new int[hw * hh];
		int count = 0;
		java.util.List<int[]> stamps = new java.util.ArrayList<>();
		for (int start = 0; start < on.length; start++) {
			if (!on[start] || label[start] != 0) continue;
			count++;
			int sp = 0; stack[sp++] = start; label[start] = count;
			int minX = hw, minY = hh, maxX = -1, maxY = -1, area = 0; double cx = 0, cy = 0;
			java.util.List<Integer> members = new java.util.ArrayList<>();
			while (sp > 0) {
				int p = stack[--sp]; int px = p % hw, py = p / hw;
				members.add(p); area++; cx += px; cy += py;
				minX = Math.min(minX, px); maxX = Math.max(maxX, px); minY = Math.min(minY, py); maxY = Math.max(maxY, py);
				for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
					int x = px + dx, y = py + dy;
					if (x < 0 || y < 0 || x >= hw || y >= hh) continue;
					int q = y * hw + x;
					if (on[q] && label[q] == 0) { label[q] = count; stack[sp++] = q; }
				}
			}
			if (maxX - minX > 5 || maxY - minY > 5 || area < 2) continue; // larger than a block: the grid snap draws it
			cx /= area; cy /= area;
			// Part of a larger shape (a corner the median rounded off, an end of a line): the ring around it has its colour.
			int seedAt = order0(members, half, bg);
			int seed = half[seedAt];
			double near = dist(seed, bg[seedAt]) * 0.5;
			int like = 0;
			for (int y = minY - 2; y <= maxY + 2; y++) for (int x = minX - 2; x <= maxX + 2; x++) {
				if (x < 0 || y < 0 || x >= hw || y >= hh || (x >= minX && x <= maxX && y >= minY && y <= maxY)) continue;
				if (label[y * hw + x] != count && dist(half[y * hw + x], seed) < near) like++;
			}
			if (like > 0) continue;
			// Core colour: the strongest half of its pixels.
			Integer[] order = members.toArray(new Integer[0]);
			java.util.Arrays.sort(order, (p, q) -> Double.compare(dist(half[q], bg[q]), dist(half[p], bg[p])));
			int m = Math.max(1, area / 2); long sr = 0, sg = 0, sb = 0;
			for (int i = 0; i < m; i++) { int c = half[order[i]]; sr += c >> 16 & 255; sg += c >> 8 & 255; sb += c & 255; }
			int core = (int) (sr / m) << 16 | (int) (sg / m) << 8 | (int) (sb / m);
			// Wipe every cell it touched back to the median there.
			int s = b / 2; // half pixels per cell
			for (int gy = minY / s; gy <= maxY / s && gy < gh; gy++) for (int gx = minX / s; gx <= maxX / s && gx < gw; gx++) {
				grid[gy * gw + gx] = bg[Math.min(hh - 1, gy * s + s / 2) * hw + Math.min(hw - 1, gx * s + s / 2)];
			}
			int gx = Math.min(gw - 1, (int) ((cx + 0.5) / s)), gy = Math.min(gh - 1, (int) ((cy + 0.5) / s));
			stamps.add(new int[] { gy * gw + gx, core, area });
		}
		for (int[] st : stamps) {
			int k = st[0], core = st[1];
			double wgt = Math.min(1.0, Math.sqrt(Math.min(st[2], s2(b)) / (double) s2(b)) * 1.6);
			int base = grid[k];
			int r = (int) Math.round((base >> 16 & 255) + ((core >> 16 & 255) - (base >> 16 & 255)) * wgt);
			int g = (int) Math.round((base >> 8 & 255) + ((core >> 8 & 255) - (base >> 8 & 255)) * wgt);
			int bl = (int) Math.round((base & 255) + ((core & 255) - (base & 255)) * wgt);
			grid[k] = r << 16 | g << 8 | bl;
			stamped[k] = true;
		}
		return stamps.size();
	}

	/** The member that stands out most from the median. */
	static int order0(java.util.List<Integer> members, int[] half, int[] bg) {
		int best = members.get(0);
		for (int p : members) if (dist(half[p], bg[p]) > dist(half[best], bg[best])) best = p;
		return best;
	}

	/** A cell's area in half-size pixels. */
	static int s2(int b) { return (b / 2) * (b / 2); }
	/** Share of a cell's (median-filtered) pixels nearer {@code x} than {@code c}: how much of the cell the art gives to x. */
	static double support(int[] px, int w, int b, int gx, int gy, int x, int c) {
		int n = 0;
		for (int j = 0; j < b; j++) for (int i = 0; i < b; i++) {
			int p = px[(gy * b + j) * w + gx * b + i];
			if (dist(p, x) < dist(p, c)) n++;
		}
		return n / (double) (b * b);
	}

	/**
	 * Edge consistency: a lone cell that sticks out of a straight or staircase edge, or a lone gap in one (or in a streak), takes
	 * the colour its edge neighbours agree on: both neighbours across it (left-right or up-down) share a colour it lacks, or
	 * three of its four do. Only when the art supports it (at least 30 % of the cell is nearer that colour), so a real one-cell
	 * feature (a line's end, a star) stays. Repeated until nothing changes (at most 3 passes). Returns the cells changed.
	 */
	static int tidy(int[] grid, int[] px, int w, int b, int gw, int gh, boolean[] keep) {
		int changed = 0;
		for (int pass = 0; pass < 3; pass++) {
			int[] next = grid.clone();
			int now = 0;
			for (int gy = 1; gy < gh - 1; gy++) for (int gx = 1; gx < gw - 1; gx++) {
				int k = gy * gw + gx;
				if (keep[k]) continue;
				int c = grid[k];
				int l = grid[k - 1], r = grid[k + 1], u = grid[k - gw], d = grid[k + gw];
				int[] nb = { l, r, u, d };
				int x = -1;
				if (dist(l, r) < SAME && dist(l, c) >= SPLIT * 2) x = l;
				else if (dist(u, d) < SAME && dist(u, c) >= SPLIT * 2) x = u;
				else {
					for (int i = 0; i < 4 && x < 0; i++) {
						int agree = 0;
						for (int j = 0; j < 4; j++) if (dist(nb[i], nb[j]) < SAME) agree++;
						if (agree >= 3 && dist(nb[i], c) >= SPLIT * 2) x = nb[i];
					}
				}
				if (x < 0) continue;
				// Its own colour must not be shared by a neighbour along the edge it would break (then it is part of a line).
				int same = 0;
				for (int v : nb) if (dist(v, c) < SAME) same++;
				if (same >= 2) continue;
				if (support(px, w, b, gx, gy, x, c) < 0.30) continue;
				next[k] = x;
				now++;
			}
			System.arraycopy(next, 0, grid, 0, grid.length);
			changed += now;
			if (now == 0) break;
		}
		return changed;
	}

	/**
	 * Light glows as block gradients: around a light (a cell much brighter than the cells around it: a lit window, a lantern,
	 * the moon's edge), the cells up to 3 out that the art lights (their area in the original is brighter than the snapped
	 * colour) are lightened towards the light by that much, in steps of a quarter, so the halo falls off cell by cell instead
	 * of vanishing. Also a rim light finer than a cell (a lit roof edge): a cell whose area in the original is brighter than
	 * any blend of it and its neighbours takes that area colour. Lighten-only: dark edges stay hard. Returns the cells changed.
	 */
	static int glow(int[] grid, int[] px, int w, int b, int gw, int gh, boolean[] keep) {
		int[] area = new int[gw * gh];
		for (int gy = 0; gy < gh; gy++) for (int gx = 0; gx < gw; gx++) {
			long r = 0, g = 0, bl = 0;
			for (int j = 0; j < b; j++) for (int i = 0; i < b; i++) { int p = px[(gy * b + j) * w + gx * b + i]; r += p >> 16 & 255; g += p >> 8 & 255; bl += p & 255; }
			int n = b * b;
			area[gy * gw + gx] = (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (bl / n);
		}
		// Lights: brighter than the median of the 7 x 7 cells around by a clear margin.
		boolean[] light = new boolean[gw * gh];
		int[] lums = new int[49];
		for (int gy = 0; gy < gh; gy++) for (int gx = 0; gx < gw; gx++) {
			int n = 0;
			for (int dy = -3; dy <= 3; dy++) for (int dx = -3; dx <= 3; dx++) {
				int x = Math.clamp(gx + dx, 0, gw - 1), y = Math.clamp(gy + dy, 0, gh - 1);
				lums[n++] = lum(grid[y * gw + x]);
			}
			Arrays.sort(lums, 0, n);
			int k = gy * gw + gx;
			light[k] = lum(grid[k]) > lums[n / 2] + LIGHT && lum(grid[k]) > 2 * lums[n / 2];
		}
		int[] out = grid.clone();
		int changed = 0;
		for (int gy = 0; gy < gh; gy++) for (int gx = 0; gx < gw; gx++) {
			int k = gy * gw + gx;
			if (light[k] || keep[k]) continue;
			int c = grid[k], a = area[k];
			// The nearest light within 3 cells.
			int src = -1; int best = 99;
			for (int dy = -3; dy <= 3; dy++) for (int dx = -3; dx <= 3; dx++) {
				int x = gx + dx, y = gy + dy;
				if (x < 0 || y < 0 || x >= gw || y >= gh) continue;
				int q = y * gw + x;
				int dd = Math.max(Math.abs(dx), Math.abs(dy));
				if (light[q] && dd < best) { best = dd; src = q; }
			}
			int target = -1;
			if (src >= 0) {
				int L = grid[src];
				double span = lum(L) - lum(c);
				double t = span <= 0 ? 0 : (lum(a) - lum(c)) / span;
				t = Math.floor(Math.clamp(t, 0, 0.75) * 4) / 4.0; // quarter steps
				if (t > 0) target = mix(c, L, t);
			} else {
				// A rim light: the area is brighter than the cell and not a blend of the cell and any neighbour.
				if (lum(a) - lum(c) > RIM) {
					double excess = Double.MAX_VALUE;
					for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
						int x = gx + dx, y = gy + dy;
						if ((dx == 0 && dy == 0) || x < 0 || y < 0 || x >= gw || y >= gh) continue;
						int q = grid[y * gw + x];
						excess = Math.min(excess, dist(c, a) + dist(a, q) - dist(c, q));
					}
					if (excess > RIM) target = a;
				}
			}
			if (target >= 0 && target != c) { out[k] = target; changed++; }
		}
		System.arraycopy(out, 0, grid, 0, grid.length);
		return changed;
	}

	static int mix(int a, int b, double t) {
		int r = (int) Math.round((a >> 16 & 255) + ((b >> 16 & 255) - (a >> 16 & 255)) * t);
		int g = (int) Math.round((a >> 8 & 255) + ((b >> 8 & 255) - (a >> 8 & 255)) * t);
		int bl = (int) Math.round((a & 255) + ((b & 255) - (a & 255)) * t);
		return r << 16 | g << 8 | bl;
	}
}

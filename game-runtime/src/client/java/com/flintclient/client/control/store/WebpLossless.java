package com.flintclient.client.control.store;

import com.flintclient.client.control.feature.CapePng;

/**
 * A lossless WebP (VP8L, RFC 9649) decoder in plain Java: no native code, nothing bundled. The Store keeps a lossless WebP copy
 * of each animated cape strip next to its PNG (Store/Admin {@code animation.webp}, Backend migration 20261120008150): the same
 * pixels, every channel (the colour under a transparent pixel too), in a file 30-70% smaller. A port of Flint Admin's
 * decoder ({@code src/lib/webp-lossless.ts}, {@code decodeWebpLossless}), which implements the whole format: all four
 * transforms, the colour cache, meta prefix codes and LZ77 with 2-D distances. Like it, it accepts only the simple layout
 * (RIFF, WEBP, one VP8L chunk, nothing after it), the size it was told to expect, and an alpha hint that tells the truth;
 * anything else is refused, never guessed at.
 */
public final class WebpLossless {
	private static final int NUM_LENGTH_CODES = 24;
	private static final int NUM_DISTANCE_CODES = 40;
	private static final int[] CODE_LENGTH_ORDER = {17, 18, 0, 1, 2, 3, 4, 5, 16, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15};
	/** The 120 short distance codes (RFC 9649 4.2.2): (dx, dy) pairs; distance = dx + dy * width (at least 1). */
	private static final int[] PLANE = {
		0, 1, 1, 0, 1, 1, -1, 1, 0, 2, 2, 0, 1, 2, -1, 2, 2, 1, -2, 1, 2, 2, -2, 2, 0, 3, 3, 0, 1, 3, -1, 3, 3, 1, -3, 1, 2, 3, -2, 3,
		3, 2, -3, 2, 0, 4, 4, 0, 1, 4, -1, 4, 4, 1, -4, 1, 3, 3, -3, 3, 2, 4, -2, 4, 4, 2, -4, 2, 0, 5, 3, 4, -3, 4, 4, 3, -4, 3, 5, 0,
		1, 5, -1, 5, 5, 1, -5, 1, 2, 5, -2, 5, 5, 2, -5, 2, 4, 4, -4, 4, 3, 5, -3, 5, 5, 3, -5, 3, 0, 6, 6, 0, 1, 6, -1, 6, 6, 1, -6, 1,
		2, 6, -2, 6, 6, 2, -6, 2, 4, 5, -4, 5, 5, 4, -5, 4, 3, 6, -3, 6, 6, 3, -6, 3, 0, 7, 7, 0, 1, 7, -1, 7, 5, 5, -5, 5, 7, 1, -7, 1,
		4, 6, -4, 6, 6, 4, -6, 4, 2, 7, -2, 7, 7, 2, -7, 2, 3, 7, -3, 7, 7, 3, -7, 3, 5, 6, -5, 6, 6, 5, -6, 5, 8, 0, 4, 7, -4, 7, 7, 4,
		-7, 4, 8, 1, 8, 2, 6, 6, -6, 6, 8, 3, 5, 7, -5, 7, 7, 5, -7, 5, 8, 4, 6, 7, -6, 7, 7, 6, -7, 6, 8, 5, 7, 7, -7, 7, 8, 6, 8, 7,
	};
	private static final int FAST = 8;

	private WebpLossless() {
	}

	/** Whether {@code bytes} start as a WebP file (RIFF....WEBP). */
	public static boolean isWebp(byte[] bytes) {
		return bytes.length >= 12 && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F' && bytes[8] == 'W' && bytes[9] == 'E'
			&& bytes[10] == 'B' && bytes[11] == 'P';
	}

	/**
	 * The pixels of the lossless WebP {@code bytes} (ARGB, rows top to bottom), which must be exactly {@code width} x
	 * {@code height}; {@link CapePng.Refused} for anything else.
	 */
	public static CapePng.Image decode(byte[] bytes, int width, int height) throws CapePng.Refused {
		try {
			return read(bytes, width, height);
		} catch (Bad | ArrayIndexOutOfBoundsException | NegativeArraySizeException | OutOfMemoryError e) {
			throw new CapePng.Refused("WebP: " + (e instanceof Bad ? e.getMessage() : "malformed"));
		}
	}

	/** A file that isn't what it should be. */
	private static final class Bad extends Exception {
		Bad(String reason) {
			super(reason, null, false, false);
		}
	}

	private static int u32le(byte[] b, int o) {
		return (b[o] & 255) | (b[o + 1] & 255) << 8 | (b[o + 2] & 255) << 16 | (b[o + 3] & 255) << 24;
	}

	private static boolean tag(byte[] b, int o, String t) {
		return b[o] == t.charAt(0) && b[o + 1] == t.charAt(1) && b[o + 2] == t.charAt(2) && b[o + 3] == t.charAt(3);
	}

	private static CapePng.Image read(byte[] bytes, int expectW, int expectH) throws Bad {
		if (bytes.length < 26 || !tag(bytes, 0, "RIFF") || !tag(bytes, 8, "WEBP") || !tag(bytes, 12, "VP8L")) {
			throw new Bad("not a lossless WebP file");
		}
		long riff = u32le(bytes, 4) & 0xffffffffL;
		long size = u32le(bytes, 16) & 0xffffffffL;
		if (riff + 8 != bytes.length || size + (size & 1) + 20 != bytes.length || (size & 1) == 1 && bytes[bytes.length - 1] != 0) {
			throw new Bad("unexpected file layout");
		}
		if ((bytes[20] & 255) != 0x2f) {
			throw new Bad("bad VP8L signature");
		}
		BitReader br = new BitReader(bytes, 21, (int) (20 + size));
		int width = br.read(14) + 1;
		int height = br.read(14) + 1;
		int alphaHint = br.read(1);
		if (br.read(3) != 0) {
			throw new Bad("unknown VP8L version");
		}
		if (width != expectW || height != expectH) {
			throw new Bad("unexpected size " + width + "x" + height);
		}
		int w = width;
		Transform[] transforms = new Transform[4];
		int count = 0;
		boolean[] seen = new boolean[4];
		while (br.read(1) == 1) {
			int type = br.read(2);
			if (seen[type]) {
				throw new Bad("repeated transform");
			}
			seen[type] = true;
			Transform t = new Transform(type, w, height);
			if (type == 0 || type == 1) {
				t.bits = br.read(3) + 2;
				t.data = readImage(br, sub(w, t.bits), sub(height, t.bits), false);
			} else if (type == 3) {
				int n = br.read(8) + 1;
				t.bits = n > 16 ? 0 : n > 4 ? 1 : n > 2 ? 2 : 3;
				int[] raw = readImage(br, n, 1, false);
				int[] table = new int[256]; // indices past the palette: transparent black
				for (int i = 0; i < n; i++) {
					table[i] = i > 0 ? addPixels(raw[i], table[i - 1]) : raw[i];
				}
				t.data = table;
				w = sub(w, t.bits);
			}
			transforms[count++] = t;
		}
		int[] px = readImage(br, w, height, true);
		for (int t = count - 1; t >= 0; t--) {
			px = inverse(transforms[t], px);
		}
		if (alphaHint == 0) {
			for (int v : px) {
				if (v >>> 24 != 255) {
					throw new Bad("alpha hint says opaque but pixels are not");
				}
			}
		}
		return new CapePng.Image(width, height, px);
	}

	private static final class Transform {
		final int type;
		final int w;
		final int h;
		int bits;
		int[] data;

		Transform(int type, int w, int h) {
			this.type = type;
			this.w = w;
			this.h = h;
		}
	}

	private static int sub(int size, int bits) {
		return (size + (1 << bits) - 1) >>> bits;
	}

	// ---------- pixel arithmetic ----------

	private static int avg2(int a, int b) {
		return (((a ^ b) & 0xfefefefe) >>> 1) + (a & b);
	}

	private static int addPixels(int a, int b) {
		return ((a & 0xff00ff00) + (b & 0xff00ff00)) & 0xff00ff00 | ((a & 0x00ff00ff) + (b & 0x00ff00ff)) & 0x00ff00ff;
	}

	private static int clip(int v) {
		return v < 0 ? 0 : v > 255 ? 255 : v;
	}

	private static int select(int t, int l, int tl) {
		int d = 0;
		for (int s = 0; s < 32; s += 8) {
			int a = (t >>> s) & 255;
			int b = (l >>> s) & 255;
			int c = (tl >>> s) & 255;
			d += Math.abs(b - c) - Math.abs(a - c);
		}
		return d <= 0 ? t : l;
	}

	private static int addSubFull(int a, int b, int c) {
		int out = 0;
		for (int s = 0; s < 32; s += 8) {
			out |= clip(((a >>> s) & 255) + ((b >>> s) & 255) - ((c >>> s) & 255)) << s;
		}
		return out;
	}

	private static int addSubHalf(int a, int b) {
		int out = 0;
		for (int s = 0; s < 32; s += 8) {
			int x = (a >>> s) & 255;
			int y = (b >>> s) & 255;
			out |= clip(x + (x - y) / 2) << s;
		}
		return out;
	}

	/** Predictor {@code mode} (0-13; 14 and 15 act as 0) from the left, top, top-right and top-left pixels. */
	private static int predict(int mode, int l, int t, int tr, int tl) {
		switch (mode) {
			case 1: return l;
			case 2: return t;
			case 3: return tr;
			case 4: return tl;
			case 5: return avg2(avg2(l, tr), t);
			case 6: return avg2(l, tl);
			case 7: return avg2(l, t);
			case 8: return avg2(tl, t);
			case 9: return avg2(t, tr);
			case 10: return avg2(avg2(l, tl), avg2(t, tr));
			case 11: return select(t, l, tl);
			case 12: return addSubFull(l, t, tl);
			case 13: return addSubHalf(avg2(l, t), tl);
			default: return 0xff000000;
		}
	}

	// ---------- bits and prefix codes ----------

	private static final class BitReader {
		private final byte[] data;
		private final int end;
		private int pos;
		private long buf;
		private int n;

		BitReader(byte[] data, int start, int end) {
			this.data = data;
			this.pos = start;
			this.end = end;
		}

		private void fill() {
			while (n <= 56) {
				buf |= (long) (pos < end ? data[pos] & 255 : 0) << n;
				pos++;
				n += 8;
			}
		}

		/** Reading past the chunk's last byte is an error (the zero bytes {@code fill} adds there are never real data). */
		private void check() throws Bad {
			if ((long) pos * 8 - n > (long) end * 8) {
				throw new Bad("truncated");
			}
		}

		int read(int bits) throws Bad {
			if (bits == 0) {
				return 0;
			}
			if (n < bits) {
				fill();
			}
			int v = (int) (buf & ((1L << bits) - 1));
			buf >>>= bits;
			n -= bits;
			check();
			return v;
		}

		int peek(int bits) {
			if (n < bits) {
				fill();
			}
			return (int) (buf & ((1L << bits) - 1));
		}

		void skip(int bits) throws Bad {
			buf >>>= bits;
			n -= bits;
			check();
		}
	}

	/** A canonical prefix code for reading: an 8-bit table for short codes, a canonical walk for longer ones. */
	private static final class Code {
		int single = -1;
		int[] fast;
		int[] count;
		int[] symbols;
	}

	private static int reverseBits(int code, int len) {
		int r = 0;
		for (int i = 0; i < len; i++) {
			r = (r << 1) | ((code >>> i) & 1);
		}
		return r;
	}

	private static Code makeCode(int[] lengths) throws Bad {
		Code c = new Code();
		int[] count = new int[16];
		int used = 0;
		int last = 0;
		for (int s = 0; s < lengths.length; s++) {
			if (lengths[s] != 0) {
				count[lengths[s]]++;
				used++;
				last = s;
			}
		}
		if (used == 0) {
			throw new Bad("empty prefix code");
		}
		c.count = count;
		if (used == 1) {
			c.single = last;
			return c;
		}
		// Exactly complete (no over- or under-subscribed code), as libwebp requires.
		int left = 1;
		for (int len = 1; len < 16; len++) {
			left = left * 2 - count[len];
			if (left < 0) {
				throw new Bad("over-subscribed prefix code");
			}
		}
		if (left != 0) {
			throw new Bad("incomplete prefix code");
		}
		int[] offs = new int[16];
		for (int len = 1; len < 15; len++) {
			offs[len + 1] = offs[len] + count[len];
		}
		int[] symbols = new int[used];
		for (int s = 0; s < lengths.length; s++) {
			if (lengths[s] != 0) {
				symbols[offs[lengths[s]]++] = s;
			}
		}
		int[] fast = new int[1 << FAST];
		java.util.Arrays.fill(fast, -1);
		int code = 0;
		int k = 0;
		for (int len = 1; len < 16; len++) {
			for (int i = 0; i < count[len]; i++, k++) {
				if (len <= FAST) {
					int rev = reverseBits(code, len);
					for (int x = rev; x < 1 << FAST; x += 1 << len) {
						fast[x] = (symbols[k] << 4) | len;
					}
				}
				code++;
			}
			code <<= 1;
		}
		c.fast = fast;
		c.symbols = symbols;
		return c;
	}

	private static int readSymbol(Code c, BitReader br) throws Bad {
		if (c.single >= 0) {
			return c.single;
		}
		int f = c.fast[br.peek(FAST)];
		if (f >= 0) {
			br.skip(f & 15);
			return f >> 4;
		}
		int code = 0;
		int first = 0;
		int index = 0;
		for (int len = 1; len < 16; len++) {
			code |= br.read(1);
			int n = c.count[len];
			if (code - n < first) {
				return c.symbols[index + code - first];
			}
			index += n;
			first += n;
			first <<= 1;
			code <<= 1;
		}
		throw new Bad("bad prefix code");
	}

	private static int[] readCodeLengths(BitReader br, int size) throws Bad {
		int[] lengths = new int[size];
		if (br.read(1) == 1) { // simple code: one or two symbols
			int two = br.read(1);
			int first = br.read(br.read(1) == 1 ? 8 : 1);
			if (first >= size) {
				throw new Bad("symbol out of range");
			}
			lengths[first] = 1;
			if (two == 1) {
				int second = br.read(8);
				if (second >= size) {
					throw new Bad("symbol out of range");
				}
				lengths[second] = 1;
			}
			return lengths;
		}
		int[] clLengths = new int[19];
		int n = 4 + br.read(4);
		for (int i = 0; i < n; i++) {
			clLengths[CODE_LENGTH_ORDER[i]] = br.read(3);
		}
		Code cl = makeCode(clLengths);
		int max = size;
		if (br.read(1) == 1) {
			max = 2 + br.read(2 + 2 * br.read(3));
			if (max > size) {
				throw new Bad("too many code lengths");
			}
		}
		int s = 0;
		int prev = 8;
		while (s < size) {
			if (max-- == 0) {
				break;
			}
			int v = readSymbol(cl, br);
			if (v < 16) {
				lengths[s++] = v;
				if (v != 0) {
					prev = v;
				}
				continue;
			}
			int repeat = v == 16 ? 3 + br.read(2) : v == 17 ? 3 + br.read(3) : 11 + br.read(7);
			if (s + repeat > size) {
				throw new Bad("code lengths overflow");
			}
			int fill = v == 16 ? prev : 0;
			for (int i = 0; i < repeat; i++) {
				lengths[s++] = fill;
			}
		}
		return lengths;
	}

	private static Code[] readGroup(BitReader br, int cacheSize) throws Bad {
		int[] sizes = {256 + NUM_LENGTH_CODES + cacheSize, 256, 256, 256, NUM_DISTANCE_CODES};
		Code[] g = new Code[5];
		for (int i = 0; i < 5; i++) {
			g[i] = makeCode(readCodeLengths(br, sizes[i]));
		}
		return g;
	}

	private static int prefixValue(int code, BitReader br) throws Bad {
		if (code < 4) {
			return code + 1;
		}
		int extra = (code - 2) >> 1;
		return ((2 + (code & 1)) << extra) + br.read(extra) + 1;
	}

	private static int cacheKey(int argb, int bits) {
		return (argb * 0x1e35a7bd) >>> (32 - bits);
	}

	/** One entropy-coded image (the main image when {@code main}, else a sub-image): its ARGB pixels. */
	private static int[] readImage(BitReader br, int w, int h, boolean main) throws Bad {
		int cacheBits = 0;
		if (br.read(1) == 1) {
			cacheBits = br.read(4);
			if (cacheBits < 1 || cacheBits > 11) {
				throw new Bad("bad colour cache");
			}
		}
		int metaBits = 0;
		int[] meta = null;
		int metaW = 0;
		int groupCount = 1;
		if (main && br.read(1) == 1) {
			metaBits = br.read(3) + 2;
			metaW = sub(w, metaBits);
			meta = readImage(br, metaW, sub(h, metaBits), false);
			for (int i = 0; i < meta.length; i++) {
				meta[i] = (meta[i] >>> 8) & 0xffff;
				groupCount = Math.max(groupCount, meta[i] + 1);
			}
		}
		int cacheSize = cacheBits != 0 ? 1 << cacheBits : 0;
		Code[][] groups = new Code[groupCount][];
		for (int g = 0; g < groupCount; g++) {
			groups[g] = readGroup(br, cacheSize);
		}
		int total = w * h;
		int[] out = new int[total];
		int[] cache = cacheBits != 0 ? new int[cacheSize] : null;
		int pos = 0;
		int x = 0;
		int y = 0;
		int cached = 0;
		while (pos < total) {
			Code[] g = meta != null ? groups[meta[(y >> metaBits) * metaW + (x >> metaBits)]] : groups[0];
			int s = readSymbol(g[0], br);
			if (s < 256) {
				int r = readSymbol(g[1], br);
				int b = readSymbol(g[2], br);
				int a = readSymbol(g[3], br);
				out[pos++] = (a << 24) | (r << 16) | (s << 8) | b;
				if (++x == w) {
					x = 0;
					y++;
				}
			} else if (s < 256 + NUM_LENGTH_CODES) {
				int len = prefixValue(s - 256, br);
				int dcode = prefixValue(readSymbol(g[4], br), br);
				int dist = dcode > 120 ? dcode - 120 : Math.max(1, PLANE[2 * (dcode - 1)] + PLANE[2 * (dcode - 1) + 1] * w);
				if (dist > pos || pos + len > total) {
					throw new Bad("bad backward reference");
				}
				for (int i = 0; i < len; i++, pos++) {
					out[pos] = out[pos - dist];
				}
				x += len;
				while (x >= w) {
					x -= w;
					y++;
				}
			} else {
				int k = s - 256 - NUM_LENGTH_CODES;
				if (cache == null || k >= cacheSize) {
					throw new Bad("bad colour cache index");
				}
				for (; cached < pos; cached++) {
					cache[cacheKey(out[cached], cacheBits)] = out[cached];
				}
				out[pos++] = cache[k];
				if (++x == w) {
					x = 0;
					y++;
				}
			}
		}
		return out;
	}

	private static int s8(int v) {
		return (byte) v;
	}

	private static int[] inverse(Transform t, int[] px) {
		int w = t.w;
		int h = t.h;
		if (t.type == 2) {
			for (int i = 0; i < px.length; i++) {
				int v = px[i];
				int g = (v >>> 8) & 255;
				px[i] = (v & 0xff00ff00) | (((v >>> 16) + g) & 255) << 16 | ((v + g) & 255);
			}
			return px;
		}
		if (t.type == 0) {
			int tw = sub(w, t.bits);
			for (int y = 0; y < h; y++) {
				for (int x = 0; x < w; x++) {
					int i = y * w + x;
					int p;
					if (y == 0) {
						p = x == 0 ? 0xff000000 : px[i - 1];
					} else if (x == 0) {
						p = px[i - w];
					} else {
						p = predict((t.data[(y >> t.bits) * tw + (x >> t.bits)] >>> 8) & 15, px[i - 1], px[i - w], px[i - w + 1], px[i - w - 1]);
					}
					px[i] = addPixels(px[i], p);
				}
			}
			return px;
		}
		if (t.type == 1) {
			int tw = sub(w, t.bits);
			for (int y = 0; y < h; y++) {
				for (int x = 0; x < w; x++) {
					int i = y * w + x;
					int m = t.data[(y >> t.bits) * tw + (x >> t.bits)];
					int v = px[i];
					int g2r = s8(m & 255);
					int g2b = s8((m >>> 8) & 255);
					int r2b = s8((m >>> 16) & 255);
					int g = s8((v >>> 8) & 255);
					int r = (v >>> 16) & 255;
					int b = v & 255;
					r = (r + ((g2r * g) >> 5)) & 255;
					b = (b + ((g2b * g) >> 5) + ((r2b * s8(r)) >> 5)) & 255;
					px[i] = (v & 0xff00ff00) | (r << 16) | b;
				}
			}
			return px;
		}
		// colour indexing: unpack `bits` and look each index up
		int packedW = sub(w, t.bits);
		int[] out = new int[w * h];
		int per = 1 << t.bits;
		int bitsPer = 8 >> t.bits;
		int mask = (1 << bitsPer) - 1;
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int g = (px[y * packedW + (x >> t.bits)] >>> 8) & 255;
				out[y * w + x] = t.data[(g >> ((x & (per - 1)) * bitsPer)) & mask];
			}
		}
		return out;
	}
}

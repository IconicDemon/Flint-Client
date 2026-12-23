package com.flintclient.client.render;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;

/**
 * The design metrics of one of Flint's bundled TrueType files, read from the file itself ({@code head}, {@code hhea},
 * {@code hmtx}, {@code cmap}, {@code loca}, {@code glyf}): each character's advance and ink extent in ems, before any hinting.
 *
 * <p>The engines hint each glyph and round its advance to whole pixels, one glyph at a time. At small sizes those roundings
 * add up along a line: false spaces ("reque s ts") and narrow glyphs run into their neighbours ("Fint" for "Flint").
 * {@link TextLine} places text by these unrounded advances instead, rounding only where each glyph starts. Platform-free. Any
 * thread (a file is read once).
 */
public final class FontMetrics {
	private static final String DIR = "/assets/flintclient/font/";
	/** Behind Flint's faces for the characters they lack, as their font sets have it (platform FontSets / TrueTypeText). */
	static final String FALLBACK = "inter-semibold.ttf";
	private static final Map<String, FontMetrics> FILES = new ConcurrentHashMap<>();
	/** Files that couldn't be read (asked once). */
	private static final FontMetrics NONE = new FontMetrics(new byte[0]);

	private final byte[] b;
	private int unitsPerEm;
	private int numHMetrics;
	private int hmtx;
	private int cmap12 = -1;
	private int cmap4 = -1;
	private int loca = -1;
	private int glyf = -1;
	private boolean longLoca;
	private boolean ok;

	private FontMetrics(byte[] bytes) {
		this.b = bytes;
		if (bytes.length == 0) {
			return;
		}
		try {
			int tables = u16(4);
			int head = -1;
			int hhea = -1;
			int cmap = -1;
			for (int i = 0; i < tables; i++) {
				int r = 12 + 16 * i;
				String tag = new String(bytes, r, 4, java.nio.charset.StandardCharsets.ISO_8859_1);
				int offset = (int) u32(r + 8);
				switch (tag) {
					case "head" -> head = offset;
					case "hhea" -> hhea = offset;
					case "hmtx" -> hmtx = offset;
					case "cmap" -> cmap = offset;
					case "loca" -> loca = offset;
					case "glyf" -> glyf = offset;
					default -> {
					}
				}
			}
			if (head < 0 || hhea < 0 || cmap < 0 || hmtx <= 0) {
				return;
			}
			unitsPerEm = u16(head + 18);
			longLoca = (short) u16(head + 50) != 0;
			numHMetrics = u16(hhea + 34);
			int subtables = u16(cmap + 2);
			for (int i = 0; i < subtables; i++) {
				int r = cmap + 4 + 8 * i;
				int platform = u16(r);
				int encoding = u16(r + 2);
				int at = cmap + (int) u32(r + 4);
				int format = u16(at);
				boolean unicode = platform == 0 || platform == 3 && (encoding == 1 || encoding == 10);
				if (unicode && format == 12) {
					cmap12 = at;
				} else if (unicode && format == 4 && cmap4 < 0) {
					cmap4 = at;
				}
			}
			ok = unitsPerEm > 0 && numHMetrics > 0 && (cmap12 >= 0 || cmap4 >= 0);
		} catch (RuntimeException e) {
			ok = false;
		}
	}

	/** The metrics of the bundled file {@code file} ({@code poppins-medium.ttf}), or null when it can't be read. */
	public static @Nullable FontMetrics of(@Nullable String file) {
		if (file == null) {
			return null;
		}
		FontMetrics known = FILES.computeIfAbsent(file, FontMetrics::read);
		return known.ok ? known : null;
	}

	private static FontMetrics read(String file) {
		try (InputStream in = FontMetrics.class.getResourceAsStream(DIR + file)) {
			return in == null ? NONE : new FontMetrics(in.readAllBytes());
		} catch (IOException | RuntimeException e) {
			return NONE;
		}
	}

	/** {@code cp}'s advance in ems, or NaN when the file has no glyph for it. */
	public float advanceEm(int cp) {
		int glyph = glyph(cp);
		if (glyph <= 0) {
			return Float.NaN;
		}
		int i = Math.min(glyph, numHMetrics - 1);
		return u16(hmtx + 4 * i) / (float) unitsPerEm;
	}

	/**
	 * {@code cp}'s advance in ems in the face that draws it: {@code face}'s file, else the fallback behind it, as the engines
	 * draw it; NaN when neither has it.
	 */
	public static float advanceEm(FontMetrics face, int cp) {
		float em = face.advanceEm(cp);
		if (Float.isNaN(em)) {
			FontMetrics fallback = of(FALLBACK);
			if (fallback != null) {
				em = fallback.advanceEm(cp);
			}
		}
		return em;
	}

	/** {@code cp}'s ink from its origin, {xMin, xMax} in ems, or null for a glyph without ink (or none). */
	public float @Nullable [] inkEm(int cp) {
		int glyph = glyph(cp);
		if (glyph <= 0 || loca < 0 || glyf < 0) {
			return null;
		}
		int start = longLoca ? (int) u32(loca + 4 * glyph) : 2 * u16(loca + 2 * glyph);
		int end = longLoca ? (int) u32(loca + 4 * glyph + 4) : 2 * u16(loca + 2 * glyph + 2);
		if (end <= start) {
			return null;
		}
		int at = glyf + start;
		return new float[] {(short) u16(at + 2) / (float) unitsPerEm, (short) u16(at + 6) / (float) unitsPerEm};
	}

	/** The glyph index for {@code cp}, 0 for none. */
	int glyph(int cp) {
		if (cmap12 >= 0) {
			long groups = u32(cmap12 + 12);
			for (int i = 0; i < groups; i++) {
				int r = cmap12 + 16 + 12 * i;
				long start = u32(r);
				long end = u32(r + 4);
				if (cp >= start && cp <= end) {
					return (int) (u32(r + 8) + cp - start);
				}
			}
			return 0;
		}
		if (cp > 0xFFFF) {
			return 0;
		}
		int segX2 = u16(cmap4 + 6);
		int ends = cmap4 + 14;
		int starts = ends + segX2 + 2;
		int deltas = starts + segX2;
		int ranges = deltas + segX2;
		for (int s = 0; s < segX2; s += 2) {
			int end = u16(ends + s);
			if (cp > end) {
				continue;
			}
			int start = u16(starts + s);
			if (cp < start) {
				return 0;
			}
			int delta = u16(deltas + s);
			int range = u16(ranges + s);
			if (range == 0) {
				return (cp + delta) & 0xFFFF;
			}
			int g = u16(ranges + s + range + 2 * (cp - start));
			return g == 0 ? 0 : (g + delta) & 0xFFFF;
		}
		return 0;
	}

	private int u16(int at) {
		return (b[at] & 0xFF) << 8 | b[at + 1] & 0xFF;
	}

	private long u32(int at) {
		return (long) u16(at) << 16 | u16(at + 2);
	}
}

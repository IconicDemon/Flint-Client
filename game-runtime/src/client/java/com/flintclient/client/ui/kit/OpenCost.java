package com.flintclient.client.ui.kit;

/**
 * What a Flint screen's opening spends its render-thread time on, for the log ({@link PaintMeter}'s first-frame line and the
 * menu readying's steps): font sets made (and how many of them weren't prepared on a worker first), glyphs rasterised (1.8.9's
 * own TrueType text), mask shapes rasterised here or adopted ready-made, atlas textures replaced, row uploads and layouts. Each
 * is a rare event (a font set, a shape: once each), so two clock reads per event and plain counters cost nothing per frame.
 * {@link #snapshot} and {@link #since} read them around a span. Platform-free. Render thread.
 */
public final class OpenCost {
	/** The counters, by index: a count and its nanoseconds side by side. */
	static final int FONTS = 0;
	static final int FONTS_UNPREPARED = 2;
	static final int GLYPHS = 4;
	static final int SHAPES = 6;
	static final int SHAPES_READY = 8;
	static final int ATLAS_NEW = 10;
	static final int UPLOADS = 12;
	static final int LAYOUTS = 14;
	private static final int SIZE = 16;
	private static final long[] COUNTS = new long[SIZE];

	private OpenCost() {
	}

	private static void add(int at, long nanos) {
		COUNTS[at]++;
		COUNTS[at + 1] += nanos;
	}

	/** A font set made ({@code prepared}: its file and glyphs read on a worker first). */
	public static void fontSet(long nanos, boolean prepared) {
		add(prepared ? FONTS : FONTS_UNPREPARED, nanos);
	}

	/** A glyph rasterised on the render thread (1.8.9's TrueType text). */
	public static void glyph(long nanos) {
		add(GLYPHS, nanos);
	}

	/** A mask shape rasterised on the render thread. */
	public static void shape(long nanos) {
		add(SHAPES, nanos);
	}

	/** A mask shape made ahead (on the warm-up thread) written into the atlas. */
	public static void shapeReady(long nanos) {
		add(SHAPES_READY, nanos);
	}

	/** A new atlas texture (grown or repacked), or a block picture's own texture. */
	public static void atlasTexture(long nanos) {
		add(ATLAS_NEW, nanos);
	}

	/** Rows of an atlas uploaded. */
	public static void upload(long nanos) {
		add(UPLOADS, nanos);
	}

	/** A screen laid out. */
	public static void layout(long nanos) {
		add(LAYOUTS, nanos);
	}

	/** The counters now, for {@link #since}. */
	public static long[] snapshot() {
		return COUNTS.clone();
	}

	/** The counters now into {@code into} (reused, so a per-frame caller allocates nothing). */
	public static void snapshot(long[] into) {
		System.arraycopy(COUNTS, 0, into, 0, SIZE);
	}

	/** An array for {@link #snapshot(long[])}. */
	public static long[] counters() {
		return new long[SIZE];
	}

	/** Whether anything was counted since {@code before}. */
	static boolean any(long[] before) {
		for (int i = 0; i < SIZE; i += 2) {
			if (COUNTS[i] != before[i]) {
				return true;
			}
		}
		return false;
	}

	/** What was spent since {@code before}, for a log line ("" when nothing was): "3 font sets 2.1 ms, 40 shapes 4.0 ms, ...". */
	public static String since(long[] before) {
		StringBuilder out = new StringBuilder();
		part(out, before, FONTS, "font set", "font sets");
		part(out, before, FONTS_UNPREPARED, "unprepared font set", "unprepared font sets");
		part(out, before, GLYPHS, "glyph", "glyphs");
		part(out, before, SHAPES, "shape rasterised", "shapes rasterised");
		part(out, before, SHAPES_READY, "shape made ahead", "shapes made ahead");
		part(out, before, ATLAS_NEW, "atlas texture", "atlas textures");
		part(out, before, UPLOADS, "upload", "uploads");
		part(out, before, LAYOUTS, "layout", "layouts");
		return out.toString();
	}

	/** The nanoseconds counted at {@code at} since {@code before} (tests and the readying's step log). */
	static long nanosSince(long[] before, int at) {
		return COUNTS[at + 1] - before[at + 1];
	}

	private static void part(StringBuilder out, long[] before, int at, String one, String many) {
		long n = COUNTS[at] - before[at];
		if (n == 0) {
			return;
		}
		if (out.length() > 0) {
			out.append(", ");
		}
		out.append(n).append(' ').append(n == 1 ? one : many).append(' ')
			.append(String.format(java.util.Locale.ROOT, "%.1f", (COUNTS[at + 1] - before[at + 1]) / 1_000_000.0)).append(" ms");
	}
}

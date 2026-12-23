package com.flintclient.client.render;

import com.flintclient.client.platform.FontRef;
import com.flintclient.client.platform.TextEngine;
import com.flintclient.client.platform.TextRun;
import org.jspecify.annotations.Nullable;

/**
 * A piece of text in one {@link FontFace} (a {@link FlintFonts} role or a {@link ScaledFont}), with its
 * styled components and pixel widths cached per scale, so drawing it allocates nothing. Optional
 * tracking (letter spacing, in em) is applied per character and rounded to whole pixels.
 *
 * <p>A scale is pixels per unit, usually a whole number. At a fractional one (Flint's main menu, sized from the window) the
 * face is drawn as the same typeface at its size in pixels, rasterised for exactly that ({@link #atScale}), so it is as crisp
 * as at a whole scale.
 *
 * <p>A line that has to fit a width ({@link Canvas#text(TextLine, int, int, int, int)}) keeps one
 * shortened copy ending in an ellipsis, rebuilt only when the text, scale or width changes.
 */
public final class TextLine {
	private static final String ELLIPSIS = "…";
	private static final TextRun[] EMPTY_RUNS = new TextRun[0];
	private static final int[] EMPTY_OFFSETS = new int[0];
	/** Cap height of Minecraft's own font, in its pixels. */
	static final float MC_CAP_UNITS = 7.0F;

	/**
	 * Lines are laid out by their face's design advances ({@link #placeByDesign}) where the engine draws design-width glyphs
	 * ({@link TextEngine#designLayout}); off only for tests with a fake font.
	 */
	static boolean byDesign = true;

	private final FontFace face;
	private final float trackingEm;
	private String text;
	private int scale = -1;
	private TextRun whole;
	private TextRun[] glyphs;
	private int[] offsets;
	private int widthPx;
	/** Screen pixels per font unit as drawn ({@link FontFace#drawScale}). */
	private int drawScale;
	/** Cap height in pixels as last prepared. */
	private float capPx;
	/** Text the bundled font can't show (for example CJK) is drawn in Minecraft's own font instead. */
	private boolean fallback;
	/** The shortened copy for {@link #fitMaxPx} at {@link #fitScale} (-1 when there is none). */
	private @Nullable TextLine fit;
	private int fitMaxPx = -1;
	private int fitScale = -1;
	/** The copy drawn under a zoom ({@link #zoomed}): this text rasterised for its zoomed size. */
	private @Nullable TextLine zoomed;
	/** Pixels per unit (scale × zoom) this line was last asked to draw at under a zoom, and the frame it was first asked. */
	private float zoomSeen = -1;
	private int zoomSince;
	/** Whether {@link #zoomSeen} held from one frame to the next (a zoom at rest, not an animation). */
	private boolean zoomSteady;
	/** For a zoomed copy: the zoom it is drawn at; a fixed Minecraft-font scale is multiplied by it, to a whole number. */
	private float pixelZoom = 1;
	/** Drawn in dark ink ({@link #inked}): its faces' coverage raised ({@link FontRef#dark}). */
	private boolean dark;
	/** This line's copy for dark ink, made when it is first drawn in it. */
	private @Nullable TextLine darkTwin;
	/** The scale this line was last prepared at, for {@link #inked}. */
	private float preparedScale = Float.NaN;

	public TextLine(FontFace face, String text) {
		this(face, text, 0.0F);
	}

	public TextLine(FontFace face, String text, float trackingEm) {
		this.face = face;
		this.text = text;
		this.trackingEm = trackingEm;
	}

	public FontFace face() {
		return face;
	}

	/** The face, under its older name. */
	public FontFace role() {
		return face;
	}

	public String text() {
		return text;
	}

	public void set(String text) {
		if (!text.equals(this.text)) {
			this.text = text;
			scale = -1;
			fitScale = -1;
		}
	}

	/** Whether {@code scale} is a whole number of pixels per unit (as good as: the main menu's scales are tenth steps). */
	static boolean whole(float scale) {
		return Math.abs(scale - Math.round(scale)) < 0.001F;
	}

	/**
	 * The cache key for a scale: Minecraft's font in place of this face's is cached apart from it, and so is a fractional
	 * scale (in hundredths).
	 */
	private static int key(float guiScale) {
		int mode = PixelFace.everywhere();
		int base = whole(guiScale) ? Math.round(guiScale) : 10_000 + Math.round(guiScale * 100.0F);
		// Minecraft's font is cached by its mode; Flint's own road (OFF) has one face.
		if (mode != PixelFace.OFF) {
			return base + 100_000 * (mode + 1);
		}
		// The clean faces (Poppins, Space Grotesk) apart: a line laid out in one is made again in the other.
		return base + 10_000_000 * UiFont.faceKey();
	}

	/**
	 * The face that draws {@code shown} at the fractional scale {@code scale} when drawn at one pixel per unit: the same
	 * typeface at its size in pixels (a {@link ScaledFont}, rasterised for exactly that size, or Minecraft's font for that
	 * size); null for a face that has no such form (it is then drawn at the nearest whole scale).
	 */
	static @Nullable FontFace atScale(FontFace shown, float scale) {
		if (shown instanceof FlintFonts role) {
			return ScaledFont.exact(role, role.size * scale);
		}
		if (shown instanceof ScaledFont scaled) {
			return scaled.resized(scaled.size() * scale);
		}
		if (shown instanceof PixelFace pixels) {
			return pixels.fixedScale() > 0 ? pixels : PixelFace.of(pixels.size() * scale);
		}
		return null;
	}

	/**
	 * The font {@code face}'s text is measured and drawn in (light ink) at {@code scale} pixels per unit, as {@link #prepare} picks
	 * it: the face at its size in pixels at a fractional scale; Minecraft's font where the font setting shows it. For the menu
	 * readying ({@code control.rshift.MenuRehearsal}), which makes a screen's fonts ahead of its text. Render thread.
	 */
	public static FontRef fontAt(FontFace face, float scale) {
		FontFace shown = PixelFace.shown(face);
		int at = Math.max(1, Math.round(scale));
		if (!whole(scale)) {
			FontFace exact = atScale(shown, scale);
			if (exact != null) {
				shown = exact;
				at = 1;
			}
		}
		return shown.forScale(at);
	}

	void prepare(int guiScale, TextEngine engine) {
		prepare((float) guiScale, engine);
	}

	void prepare(float guiScale, TextEngine engine) {
		int key = key(guiScale);
		if (key == scale) {
			return;
		}
		scale = key;
		preparedScale = guiScale;
		FontFace face = PixelFace.shown(this.face);
		if (pixelZoom != 1.0F && face instanceof PixelFace pixels && pixels.fixedScale() > 0) {
			// Minecraft's font at a fixed scale, zoomed: a whole scale, so it stays a bitmap drawn crisp.
			face = PixelFace.fixed(zoomedPixelScale(pixels.fixedScale(), pixelZoom));
		}
		int at = Math.max(1, Math.round(guiScale));
		if (!whole(guiScale)) {
			FontFace exact = atScale(face, guiScale);
			if (exact != null) {
				face = exact;
				at = 1;
			}
		}
		fallback = !face.covers(text);
		// Minecraft's font is a bitmap: a whole number of pixels per font pixel, the one whose capitals (7 font pixels) come
		// nearest this face's. The GUI scale itself drew them at Minecraft's own size, over twice the height of Flint's body text
		// (the 0.9.1 notes' list of languages ran over the lines below it).
		drawScale = fallback ? fallbackScale(face.capHeightPx(at)) : face.drawScale(at);
		capPx = fallback ? MC_CAP_UNITS * drawScale : face.capHeightPx(at);
		FontRef font = fallback ? FontRef.MINECRAFT : face.forScale(at);
		if (dark) {
			font = font.dark();
		}
		if (!fallback && com.flintclient.client.platform.Services.deferText(font, text)) {
			// A menu readied out of sight (control.rshift.MenuRehearsal): measuring now would make the font (or, on 1.8.9, rasterise
			// glyphs) on the spot, a 1-20 ms step. That is asked for, made in a step of its own, and the line stays unprepared (an
			// estimate of its width meanwhile; measured for real when it is next laid out or drawn). Nothing is drawn: the frame is
			// silent.
			scale = -1;
			whole = null;
			glyphs = EMPTY_RUNS;
			offsets = EMPTY_OFFSETS;
			widthPx = Math.round(text.codePointCount(0, text.length()) * capPx * 0.75F);
			return;
		}
		// Minecraft's font renderer hints each glyph's shape and advance together: its own layout is the one those shapes fit
		// (placed by the design instead, words widened by 1-2 px at 17-19 px and glyphs overlapped at 9 px; on 1.19.x, whose
		// advances are fractional, gaps came out uneven: "Skin s").
		FontMetrics metrics = fallback || !byDesign || !engine.designLayout() ? null : FontMetrics.of(face.fontFile());
		if (metrics != null) {
			placeByDesign(engine, font, metrics, Math.max(1, Math.round(face.size() * at)), trackingEm * face.size() * at);
			return;
		}
		if (trackingEm == 0.0F) {
			whole = engine.run(text, font);
			widthPx = Math.round(engine.width(whole) * drawScale);
			glyphs = null;
			offsets = null;
			return;
		}
		int tracking = Math.round(trackingEm * face.size() * at);
		int[] codepoints = text.codePoints().toArray();
		glyphs = new TextRun[codepoints.length];
		offsets = new int[codepoints.length];
		int x = 0;
		for (int i = 0; i < codepoints.length; i++) {
			glyphs[i] = engine.run(Character.toString(codepoints[i]), font);
			offsets[i] = x;
			x += Math.round(engine.width(glyphs[i]) * drawScale);
			if (i < codepoints.length - 1) {
				x += tracking;
			}
		}
		widthPx = x;
		whole = null;
	}

	/**
	 * Lays the line out by the face's design advances ({@link FontMetrics}: {@code emPx} pixels per em, the size the engine
	 * rasterises it at), as {@link #segments} places and cuts it: each word starts on the pixel nearest its unrounded place and
 * no gap inside it opens more than half a pixel past the design.
	 * The engine's own advances are hinted, each rounded to whole pixels, and those roundings added up along a line into false
	 * spaces and glyphs run together at small sizes ("reque s ts", "Fint" for "Flint").
	 */
	private void placeByDesign(TextEngine engine, FontRef font, FontMetrics metrics, float emPx, float trackingPx) {
		int[] codepoints = text.codePoints().toArray();
		int n = codepoints.length;
		int[] hinted = new int[n];
		float[] pen = new float[n + 1];
		boolean[] wordStart = new boolean[n];
		for (int i = 0; i < n; i++) {
			wordStart[i] = Character.isWhitespace(codepoints[i]) || i > 0 && Character.isWhitespace(codepoints[i - 1]);
			hinted[i] = Math.round(engine.width(engine.run(Character.toString(codepoints[i]), font)) * drawScale);
			float em = FontMetrics.advanceEm(metrics, codepoints[i]);
			pen[i + 1] = pen[i] + (Float.isNaN(em) ? hinted[i] : em * emPx) + (i < n - 1 ? trackingPx : 0.0F);
		}
		int[] starts = new int[n + 1];
		int[] origins = new int[n + 1];
		int count = segments(pen, hinted, wordStart, trackingPx != 0.0F, starts, origins);
		glyphs = new TextRun[count];
		offsets = new int[count];
		StringBuilder part = new StringBuilder();
		for (int k = 0; k < count; k++) {
			part.setLength(0);
			int end = k + 1 < count ? starts[k + 1] : n;
			for (int i = starts[k]; i < end; i++) {
				part.appendCodePoint(codepoints[i]);
			}
			glyphs[k] = engine.run(part.toString(), font);
			offsets[k] = origins[k];
		}
		widthPx = Math.round(pen[n]);
		whole = null;
	}

	/**
	 * Places a line of {@code hinted.length} glyphs on whole pixels and cuts it into runs the engine draws as they are.
	 * {@code pen[i]} is glyph i's ideal place (pixels from the line's start, unrounded). The glyphs take the whole pixels that
	 * keep every gap inside a word within half a pixel wider (a gap that opens more reads as a space, "dis tribute") and less
	 * than a pixel narrower than the design's, every gap at a space ({@code wordStart[i]}, or a whitespace glyph) within a pixel
	 * either way, each glyph within a pixel of its ideal place (further only where no placement can hold that), and of those
	 * the one nearest the design. A run goes on while the engine's own advance lands each glyph where it was placed; {@code single} (tracked
	 * text, whose runs carry no tracking) makes every glyph its own run. Fills {@code starts} (each run's first glyph) and
	 * {@code origins} (its pixel), returns the number of runs. Pure.
	 */
	static int segments(float[] pen, int[] hinted, boolean @Nullable [] wordStart, boolean single, int[] starts, int[] origins) {
		int n = hinted.length;
		int[] place = new int[n];
		if (n > 0) {
			place(pen, n, wordStart, place);
		}
		int count = 0;
		for (int i = 0; i < n; i++) {
			if (i == 0 || single || place[i] != place[i - 1] + hinted[i - 1]) {
				starts[count] = i;
				origins[count] = place[i];
				count++;
			}
		}
		return count;
	}

	/** Most a gap inside a word opens past the design's, in pixels. */
	private static final float GAP_OPEN = 0.5F;
	/** What closing a space costs against any other pixel of error: a word's space stays at least its design width where it can. */
	private static final float SPACE_CLOSE_COST = 16.0F;
	/** Each glyph's candidate pixels: its nearest and this many either side. */
	private static final int REACH = 2;

	/** {@link #segments}' placement of the line's {@code len} glyphs into {@code place}: dynamic programming. */
	private static void place(float[] pen, int len, boolean @Nullable [] wordStart, int[] place) {
		int from = 0;
		int width = 2 * REACH + 1;
		float[] cost = new float[len * width];
		int[] back = new int[len * width];
		for (float drift = 1.0F; ; drift += 0.5F) {
			boolean any = false;
			for (int i = 0; i < len; i++) {
				float ideal = pen[from + i];
				int near = Math.round(ideal);
				any = false;
				for (int c = 0; c < width; c++) {
					int at = near - REACH + c;
					float off = at - ideal;
					int k = i * width + c;
					cost[k] = Float.POSITIVE_INFINITY;
					if (Math.abs(off) > drift + 1.0E-4F) {
						continue;
					}
					if (i == 0) {
						cost[k] = off * off;
						any = true;
						continue;
					}
					float design = ideal - pen[from + i - 1];
					int nearBefore = Math.round(pen[from + i - 1]);
					for (int b = 0; b < width; b++) {
						float before = cost[(i - 1) * width + b];
						if (before == Float.POSITIVE_INFINITY) {
							continue;
						}
						float error = at - (nearBefore - REACH + b) - design;
						boolean space = wordStart != null && wordStart[from + i];
						// A word's own gaps may close by under a pixel or open by half of one; the gap before a word (a space) may open by
						// under a pixel and closes only when nothing else holds (it costs far more than any other error): closed by a
						// whole pixel, a small caption's space was no wider than the gaps between its letters ("Notsent").
						if (error > (space ? 1.0F - 1.0E-4F : GAP_OPEN + 1.0E-4F) || error <= -1.0F) {
							continue;
						}
						float total = before + (space && error < 0 ? SPACE_CLOSE_COST : 1.0F) * error * error + off * off;
						if (total < cost[k]) {
							cost[k] = total;
							back[k] = b;
							any = true;
						}
					}
				}
				if (!any) {
					break;
				}
			}
			if (any) {
				int last = (len - 1) * width;
				int best = 0;
				for (int c = 1; c < width; c++) {
					if (cost[last + c] < cost[last + best]) {
						best = c;
					}
				}
				for (int i = len - 1; i >= 0; i--) {
					place[from + i] = Math.round(pen[from + i]) - REACH + best;
					best = back[i * width + best];
				}
				return;
			}
			if (drift >= REACH) {
				// No placement holds the gaps (never at text sizes): each glyph on its nearest pixel.
				for (int i = 0; i < len; i++) {
					place[from + i] = Math.round(pen[from + i]);
				}
				return;
			}
		}
	}

	/**
	 * Screen pixels per font pixel for text drawn in Minecraft's font in place of a face whose capitals are {@code faceCapPx}
	 * high: the whole number that brings Minecraft's capitals nearest that height, at least 1.
	 */
	static int fallbackScale(float faceCapPx) {
		return Math.max(1, Math.round(faceCapPx / MC_CAP_UNITS));
	}

	/**
	 * This text rasterised for drawing at {@code scale × zoom} pixels per unit, for a {@code Canvas#pushZoom} at rest: drawn
	 * without the zoom, at its zoomed size and on whole pixels, it is as crisp as unzoomed text. Glyphs rasterised for
	 * {@code scale} and enlarged by the zoom are drawn with nearest filtering, so at 1.25x every fourth pixel came out twice
	 * (soft, blocky headings: the Daily Rewards title). Null while the zoom is still changing ({@code frame}: the canvas's frame
	 * count): an animation keeps the enlarged glyphs, so it never makes a font per frame; the zoom it settles at gets its own.
	 */
	@Nullable TextLine zoomed(float scale, float zoom, int frame, TextEngine engine) {
		float at = scale * zoom;
		if (Math.abs(at - zoomSeen) > 0.0005F) {
			zoomSeen = at;
			zoomSince = frame;
			zoomSteady = false;
			return null;
		}
		if (!zoomSteady) {
			if (frame == zoomSince) {
				return null;
			}
			zoomSteady = true;
		}
		TextLine copy = zoomed;
		if (copy == null) {
			copy = new TextLine(face, text, trackingEm);
			zoomed = copy;
		}
		copy.set(text);
		if (copy.pixelZoom != zoom) {
			copy.pixelZoom = zoom;
			copy.scale = -1;
		}
		copy.prepare(at, engine);
		return copy;
	}

	/**
	 * The whole pixel scale for Minecraft's font at {@code fixedScale} zoomed by {@code zoom}: the nearest, unless that is more than
	 * a tenth larger than the zoomed size (2 at 1.25x: 3 is 2.5 plus a fifth, and the line would run into what the layout put
	 * beside it), then the one below; at least 1. Pure.
	 */
	static int zoomedPixelScale(int fixedScale, float zoom) {
		float exact = fixedScale * zoom;
		int nearest = Math.round(exact);
		return Math.max(1, nearest > exact * 1.1F ? (int) Math.floor(exact) : nearest);
	}

	/**
	 * This line as drawn in {@code argb}: for dark ink (a light surface under it) its copy in faces with raised coverage,
	 * prepared at this line's scale (laid out the same, glyph for glyph); this line itself for light ink and Minecraft's font.
	 * Prepared first ({@link #prepare}).
	 */
	TextLine inked(int argb, TextEngine engine) {
		if (dark || fallback || Float.isNaN(preparedScale) || !darkInk(argb)) {
			return this;
		}
		TextLine twin = darkTwin;
		if (twin == null) {
			twin = new TextLine(face, text, trackingEm);
			twin.dark = true;
			twin.pixelZoom = pixelZoom;
			darkTwin = twin;
		}
		twin.set(text);
		twin.prepare(preparedScale, engine);
		return twin.fallback ? this : twin;
	}

	/** Whether {@code argb} is dark ink: its colour under half luminance (so the surface under it is light). Pure. */
	static boolean darkInk(int argb) {
		int r = argb >>> 16 & 255;
		int g = argb >>> 8 & 255;
		int b = argb & 255;
		return 0.2126F * r + 0.7152F * g + 0.0722F * b < 127.5F;
	}

	/** Cap height in pixels as last prepared. */
	float preparedCapPx() {
		return capPx;
	}

	/** Whether this line was last prepared in Minecraft's font because the face lacks some of its characters. */
	public boolean fallback() {
		return fallback;
	}

	TextLine fitted(int guiScale, TextEngine engine, int maxPx) {
		return fitted((float) guiScale, engine, maxPx);
	}

	/**
	 * This line, or a copy cut short with an ellipsis so it is at most {@code maxPx} wide (whole
	 * characters only, trailing spaces dropped). Built only when the text, scale or width changes; a width
	 * between the copy's own and the one it was built for gives the same copy, so measuring a line with
	 * {@code maxPx} and then drawing it at the width that returned reuses it.
	 */
	TextLine fitted(float guiScale, TextEngine engine, int maxPx) {
		prepare(guiScale, engine);
		if (widthPx <= maxPx) {
			return this;
		}
		if (fit != null && fitScale == key(guiScale) && reusesFit(fit.widthPx, fitMaxPx, maxPx)) {
			return fit;
		}
		if (fit == null) {
			fit = new TextLine(face, "", trackingEm);
		}
		fitScale = key(guiScale);
		fitMaxPx = maxPx;
		fit.set(ELLIPSIS);
		int[] ends = cutPoints(text);
		// Binary search for the longest prefix that still fits with the ellipsis.
		int lo = 0;
		int hi = ends.length - 1;
		String best = ELLIPSIS;
		while (lo <= hi) {
			int mid = (lo + hi) >>> 1;
			String candidate = text.substring(0, ends[mid]).stripTrailing() + ELLIPSIS;
			fit.set(candidate);
			fit.prepare(guiScale, engine);
			if (fit.widthPx <= maxPx) {
				best = candidate;
				lo = mid + 1;
			} else {
				hi = mid - 1;
			}
		}
		fit.set(best);
		fit.prepare(guiScale, engine);
		if (scale == -1 || fit.scale == -1) {
			// Cut from estimates (its font not made yet, out of sight): never kept for a real drawing.
			fitScale = -1;
		}
		return fit;
	}

	/**
	 * Whether the copy built for {@code fitMaxPx} ({@code fitWidthPx} wide) is also the one for
	 * {@code maxPx}: the same width, or a narrower one it still fits in (every longer prefix was already
	 * too wide). The same width also covers a copy that is only the ellipsis and still too wide.
	 */
	static boolean reusesFit(int fitWidthPx, int fitMaxPx, int maxPx) {
		return maxPx == fitMaxPx || fitWidthPx <= maxPx && maxPx <= fitMaxPx;
	}

	/** The char index after each of the first n-1 code points (prefix ends, shortest first, never the whole text). */
	static int[] cutPoints(String text) {
		int count = text.codePointCount(0, text.length());
		int[] ends = new int[Math.max(0, count - 1) + 1];
		int index = 0;
		ends[0] = 0;
		for (int i = 1; i < ends.length; i++) {
			index += Character.charCount(text.codePointAt(index));
			ends[i] = index;
		}
		return ends;
	}

	/** Cap height in pixels for the font actually used. */
	public float capHeightPx(int guiScale) {
		return capHeightPx((float) guiScale);
	}

	/** Cap height in pixels for the font actually used, at a scale that may be fractional. */
	public float capHeightPx(float guiScale) {
		if (key(guiScale) == scale) {
			return capPx;
		}
		return capHeightPx(face, guiScale);
	}

	/** Cap height in pixels of {@code face} (as shown now: {@link PixelFace#shown}) at a scale that may be fractional. */
	static float capHeightPx(FontFace face, float guiScale) {
		FontFace shown = PixelFace.shown(face);
		if (!whole(guiScale)) {
			FontFace exact = atScale(shown, guiScale);
			if (exact != null) {
				return exact.capHeightPx(1);
			}
		}
		return shown.capHeightPx(Math.max(1, Math.round(guiScale)));
	}

	/** Screen pixels per font unit, at the GUI scale it was last prepared for. */
	int drawScale() {
		return drawScale;
	}

	/** Width in pixels at the GUI scale it was last prepared for. */
	public int widthPx() {
		return widthPx;
	}

	TextRun whole() {
		return whole;
	}

	TextRun[] glyphs() {
		return glyphs;
	}

	int[] offsets() {
		return offsets;
	}
}

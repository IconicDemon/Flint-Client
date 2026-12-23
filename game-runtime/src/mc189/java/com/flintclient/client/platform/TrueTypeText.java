package com.flintclient.client.platform;

import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.logging.log4j.LogManager;
import org.jspecify.annotations.Nullable;

/**
 * Flint's TrueType faces on Minecraft 1.8.9, whose font renderer only draws its bitmap font: Java's own font engine rasterises
 * each glyph once per face and pixel scale (antialiased, white with its coverage as alpha) into glyph pages, OpenGL textures
 * sampled without filtering, and {@link Frame#text} draws them as quads in its batch, one pixel of the page per screen pixel at
 * the scale the face was made for, so text is as crisp as on 26.x, where Minecraft rasterises the same files. Glyphs are
 * fitted to the pixel grid up and down only ({@link VerticalFit}), as FreeType's light hinting fits them on 26.x: every flat top,
 * bottom and bar on whole rows, left and right as designed, so glyphs placed by their design advances keep the design's
 * spacing. Unfitted, every bar fell across two grey rows (soft text); Java's own hinting also moved stems sideways and changed
 * widths (false gaps between letters). Measures as Minecraft's TrueType glyphs do: each glyph's design advance rounded to
 * whole pixels, no kerning, the baseline 7 units under the text's top. Platform class
 * (see {@link Clock}). Render thread.
 */
public final class TrueTypeText {
	private static final String DIR = "/assets/flintclient/font/";
	/** What a face lacks is drawn from this one, as the 26.x font sets do (platform/FontSets there). */
	private static final String FALLBACK = "inter-semibold.ttf";
	/** A glyph page's side in pixels. */
	private static final int PAGE = 1024;
	/** Past this many pages every glyph is made again as it is next drawn (sizes no longer in use are dropped). */
	private static final int MAX_PAGES = 6;
	/** Antialiased, unhinted outlines and design advances (the outlines are fitted by {@link VerticalFit}). */
	static final FontRenderContext FRC = VerticalFit.DESIGN;
	/**
	 * Coverage 0-255 to the coverage drawn for dark ink on a light surface, {@code 1 - (1 - c)^1.8}: Minecraft blends coverage
	 * straight onto the surface, which left the partly covered pixels of dark text pale (softer than light text on dark).
	 * The same curve as 26.x's {@code platform.FontGamma}.
	 */
	static final byte[] DARK_INK = darkInk(1.8);
	private static final Map<String, Font> BASE = new HashMap<>();
	private static final List<String> FAILED = new ArrayList<>();
	private static final List<Page> PAGES = new ArrayList<>();
	/** Bumped when the pages are cleared: a run holding glyphs of an older generation looks them up again. */
	private static int generation;
	private static @Nullable BufferedImage scratch;
	/** The warm-up thread's own scratch image ({@link #prepare}: never the render thread's). */
	private static @Nullable BufferedImage warmUpScratch;

	/**
	 * A glyph rasterised ahead on Flint's warm-up thread ({@link #defer}), not yet on a page: its advance, its ink box from the pen
	 * and its pixels (null for a glyph without ink). Placing it and writing it to its page is all that is left (render thread).
	 */
	private record Raster(float advance, int left, int top, int width, int height, int @Nullable [] argb) {
	}

	/** Glyphs rasterised ahead, by face and code point, until {@link #adoptPrepared} or a measure that asks for one places it. */
	private static final java.util.concurrent.ConcurrentHashMap<FontRef, java.util.concurrent.ConcurrentHashMap<Integer, Raster>> PREPARED =
		new java.util.concurrent.ConcurrentHashMap<>();
	/** Glyphs sent to the warm-up thread and not rasterised yet. */
	private static final java.util.concurrent.atomic.AtomicInteger PREPARING = new java.util.concurrent.atomic.AtomicInteger();
	/** What was sent to the warm-up thread (render thread only): each glyph once. */
	private static final Map<FontRef, java.util.Set<Integer>> ASKED = new HashMap<>();
	/** On while a menu is readied out of sight ({@link #deferring}). */
	private static boolean deferring;
	/** At most this many glyphs wait rasterised (a bound on what they hold; a menu's text is a few hundred). */
	private static final int PREPARED_MAX = 4096;

	/** One glyph of one face: its advance and, when it has ink, where it is on its page and where it sits from the pen. */
	public static final class Glyph {
		/** The advance in pixels at the face's own scale. */
		final float advance;
		/** The page's texture, or -1 for a glyph without ink (a space). */
		final int glId;
		/** Left and top of the ink from the pen on the baseline, in the face's pixels. */
		final int left;
		final int top;
		final int width;
		final int height;
		final float u0;
		final float v0;
		final float u1;
		final float v1;

		Glyph(float advance, int glId, int left, int top, int width, int height, float u0, float v0, float u1, float v1) {
			this.advance = advance;
			this.glId = glId;
			this.left = left;
			this.top = top;
			this.width = width;
			this.height = height;
			this.u0 = u0;
			this.v0 = v0;
			this.u1 = u1;
			this.v1 = v1;
		}
	}

	/** A glyph page and its shelf packing. */
	private static final class Page {
		final int glId = Texture.create(PAGE, PAGE, false);
		int x = 1;
		int y = 1;
		int row;

		/** Room for a {@code w × h} glyph (with a pixel of gap): its top left, or null when the page is full. */
		int @Nullable [] place(int w, int h) {
			if (x + w + 1 > PAGE) {
				x = 1;
				y += row + 1;
				row = 0;
			}
			if (y + h + 1 > PAGE || w + 2 > PAGE) {
				return null;
			}
			int[] at = {x, y};
			x += w + 1;
			row = Math.max(row, h);
			return at;
		}
	}

	private TrueTypeText() {
	}

	static int generation() {
		return generation;
	}

	/**
	 * On while a menu is readied out of sight ({@code control.rshift.MenuRehearsal}): a measure that would rasterise glyphs here
	 * asks for them on the warm-up thread instead ({@link #defer}). Render thread.
	 */
	static void deferring(boolean on) {
		deferring = on;
	}

	/**
	 * While {@link #deferring}: whether measuring {@code text} in {@code ref} now would rasterise a glyph (one it hasn't got);
	 * those glyphs are then rasterised on Flint's warm-up thread, for {@link #adoptPrepared} (or the first measure that needs them)
	 * to place. False when not deferring, for Minecraft's font, or when every glyph is there already. Render thread.
	 */
	static boolean defer(FontRef ref, String text) {
		if (!deferring || ref.file == null) {
			return false;
		}
		boolean missing = false;
		List<Integer> wanted = null;
		java.util.Set<Integer> asked = ASKED.computeIfAbsent(ref, r -> new java.util.HashSet<>());
		for (int i = 0; i < text.length(); ) {
			int cp = text.codePointAt(i);
			i += Character.charCount(cp);
			if (ref.glyphs.containsKey(cp)) {
				continue;
			}
			missing = true;
			if (asked.add(cp)) {
				if (wanted == null) {
					wanted = new ArrayList<>();
				}
				wanted.add(cp);
			}
		}
		if (wanted != null) {
			if (PREPARING.get() + preparedCount() + wanted.size() > PREPARED_MAX) {
				// Past the bound: these are rasterised as they are measured, as without the readying.
				asked.removeAll(wanted);
				return false;
			}
			List<Integer> cps = wanted;
			PREPARING.addAndGet(cps.size());
			Services.warmUp(() -> {
				for (int cp : cps) {
					try {
						Raster raster = prepare(ref, cp);
						PREPARED.computeIfAbsent(ref, r -> new java.util.concurrent.ConcurrentHashMap<>()).put(cp, raster);
					} catch (Throwable e) {
						// Rasterised the usual way when it is measured.
					} finally {
						PREPARING.decrementAndGet();
					}
				}
			});
		}
		return missing;
	}

	/**
	 * Glyphs rasterised ahead onto their pages until {@code budgetNanos} have gone (at least one): what a screen's first opening
	 * would otherwise rasterise in its own frame. Returns how many are still waiting (being rasterised, or rasterised and not
	 * placed). Render thread.
	 */
	static int adoptPrepared(long budgetNanos) {
		long start = System.nanoTime();
		for (var faces = PREPARED.entrySet().iterator(); faces.hasNext(); ) {
			var face = faces.next();
			FontRef ref = face.getKey();
			for (var it = face.getValue().entrySet().iterator(); it.hasNext(); ) {
				var e = it.next();
				it.remove();
				int cp = e.getKey();
				if (!ref.glyphs.containsKey(cp)) {
					ref.glyphs.put(cp, place(e.getValue()));
				}
				if (System.nanoTime() - start >= budgetNanos) {
					return backlog();
				}
			}
		}
		return backlog();
	}

	/** Glyphs being rasterised ahead or waiting to be placed. */
	static int backlog() {
		return PREPARING.get() + preparedCount();
	}

	private static int preparedCount() {
		int n = 0;
		for (var face : PREPARED.values()) {
			n += face.size();
		}
		return n;
	}

	/** Java's font for {@code ref} at its pixel size; null for Minecraft's font or a file that can't be read. */
	static synchronized @Nullable Font font(FontRef ref) {
		if (ref.awt != null || ref.file == null) {
			return ref.awt;
		}
		Font base = base(ref.file);
		if (base != null) {
			ref.awt = base.deriveFont(ref.pixelSize);
		}
		return ref.awt;
	}

	private static synchronized @Nullable Font base(String file) {
		Font known = BASE.get(file);
		if (known != null || FAILED.contains(file)) {
			return known;
		}
		try (InputStream in = TrueTypeText.class.getResourceAsStream(DIR + file)) {
			if (in == null) {
				throw new java.io.IOException(DIR + file + " is missing");
			}
			known = Font.createFont(Font.TRUETYPE_FONT, in);
			BASE.put(file, known);
		} catch (Exception e) {
			FAILED.add(file);
			LogManager.getLogger("Flint").warn("Flint: the font {} couldn't be loaded; its text is drawn in Minecraft's font", file, e);
		}
		return known;
	}

	/** {@code codepoint} in {@code ref} (made the first time: placed when it was rasterised ahead, else rasterised here). */
	static Glyph glyph(FontRef ref, int codepoint) {
		Glyph known = ref.glyphs.get(codepoint);
		if (known != null) {
			return known;
		}
		var ahead = PREPARED.get(ref);
		Raster raster = ahead == null ? null : ahead.remove(codepoint);
		if (raster != null) {
			Glyph placed = place(raster);
			ref.glyphs.put(codepoint, placed);
			return placed;
		}
		long began = System.nanoTime();
		Glyph made = make(ref, codepoint);
		ref.glyphs.put(codepoint, made);
		com.flintclient.client.ui.kit.OpenCost.glyph(System.nanoTime() - began);
		return made;
	}

	private static Glyph make(FontRef ref, int codepoint) {
		return place(rasterGlyph(ref, codepoint, false));
	}

	/** {@link #rasterGlyph} on the warm-up thread ({@link #defer}). */
	private static Raster prepare(FontRef ref, int codepoint) {
		return rasterGlyph(ref, codepoint, true);
	}

	/**
	 * {@code codepoint} in {@code ref} rasterised (its advance, ink box and pixels, the dark-ink curve applied), not yet on a page.
	 * Any thread: Java's font engine and the outline fitting only ({@code warmUp}: the warm-up thread's own scratch image).
	 */
	private static Raster rasterGlyph(FontRef ref, int codepoint, boolean warmUp) {
		Font font = font(ref);
		if (font == null) {
			return new Raster(0, 0, 0, 0, 0, null);
		}
		if (!font.canDisplay(codepoint)) {
			Font fallback = base(FALLBACK);
			if (fallback != null && fallback.canDisplay(codepoint)) {
				font = fallback.deriveFont(ref.pixelSize);
			}
		}
		GlyphVector gv = font.createGlyphVector(FRC, Character.toChars(codepoint));
		float advance = advance(gv);
		Shape outline = VerticalFit.fit(gv.getGlyphOutline(0), VerticalFit.zones(font), font.getSize2D());
		Rectangle box = box(outline);
		if (box.width <= 0 || box.height <= 0 || Character.isWhitespace(codepoint)) {
			return new Raster(advance, 0, 0, 0, 0, null);
		}
		int[] argb = rasterise(outline, box, warmUp);
		if (ref.dark) {
			for (int i = 0; i < argb.length; i++) {
				int a = argb[i] >>> 24;
				argb[i] = a == 0 ? 0 : (DARK_INK[a] & 255) << 24 | 0xFFFFFF;
			}
		}
		return new Raster(advance, box.x, box.y, box.width, box.height, argb);
	}

	/** A rasterised glyph onto the last page (a new page when it is full), as a {@link Glyph}. Render thread. */
	private static Glyph place(Raster raster) {
		float advance = raster.advance();
		int[] argb = raster.argb();
		if (argb == null) {
			return new Glyph(advance, -1, 0, 0, 0, 0, 0, 0, 0, 0);
		}
		int w = raster.width();
		int h = raster.height();
		Page page = PAGES.isEmpty() ? null : PAGES.get(PAGES.size() - 1);
		int[] at = page == null ? null : page.place(w, h);
		if (at == null) {
			if (PAGES.size() >= MAX_PAGES) {
				clear();
			}
			page = new Page();
			PAGES.add(page);
			at = page.place(w, h);
			if (at == null) {
				// Bigger than a page: no ink (never at Flint's sizes).
				return new Glyph(advance, -1, 0, 0, 0, 0, 0, 0, 0, 0);
			}
		}
		Texture.write(page.glId, at[0], at[1], w, h, argb, 0, w);
		return new Glyph(advance, page.glId, raster.left(), raster.top(), w, h, at[0] / (float) PAGE, at[1] / (float) PAGE,
			(at[0] + w) / (float) PAGE, (at[1] + h) / (float) PAGE);
	}

	static byte[] darkInk(double power) {
		byte[] lut = new byte[256];
		for (int c = 0; c < 256; c++) {
			lut[c] = (byte) Math.round(255.0 * (1.0 - Math.pow(1.0 - c / 255.0, power)));
		}
		return lut;
	}

	/** A glyph's design advance rounded to whole pixels (so a run's pen never lands between pixels). */
	static float advance(GlyphVector gv) {
		return Math.round(gv.getGlyphMetrics(0).getAdvanceX());
	}

	/** The whole pixels {@code outline} touches, from the pen on the baseline. */
	static Rectangle box(Shape outline) {
		Rectangle2D b = outline.getBounds2D();
		if (b.isEmpty()) {
			return new Rectangle();
		}
		int left = (int) Math.floor(b.getMinX());
		int top = (int) Math.floor(b.getMinY());
		return new Rectangle(left, top, (int) Math.ceil(b.getMaxX()) - left, (int) Math.ceil(b.getMaxY()) - top);
	}

	/** The glyph's ink box as white ARGB pixels, its coverage as alpha. */
	static int[] rasterise(Shape outline, Rectangle box) {
		return rasterise(outline, box, false);
	}

	/** {@link #rasterise(Shape, Rectangle)} into the render thread's scratch image, or the warm-up thread's ({@code warmUp}). */
	private static int[] rasterise(Shape outline, Rectangle box, boolean warmUp) {
		int w = box.width;
		int h = box.height;
		BufferedImage image = warmUp ? warmUpScratch : scratch;
		if (image == null || image.getWidth() < w || image.getHeight() < h) {
			image = new BufferedImage(Math.max(w, 64), Math.max(h, 64), BufferedImage.TYPE_INT_ARGB);
			if (warmUp) {
				warmUpScratch = image;
			} else {
				scratch = image;
			}
		}
		Graphics2D g = image.createGraphics();
		g.setComposite(java.awt.AlphaComposite.Clear);
		g.fillRect(0, 0, w, h);
		g.setComposite(java.awt.AlphaComposite.SrcOver);
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		// Exact coverage of the fitted outline: its rows are whole already, its columns as designed.
		g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		g.setColor(java.awt.Color.WHITE);
		g.translate(-box.x, -box.y);
		g.fill(outline);
		g.dispose();
		int[] argb = image.getRGB(0, 0, w, h, null, 0, w);
		for (int i = 0; i < argb.length; i++) {
			int a = argb[i] >>> 24;
			argb[i] = a == 0 ? 0 : a << 24 | 0xFFFFFF;
		}
		return argb;
	}

	/** Frees every page and forgets every glyph: they are made again as they are next measured or drawn. */
	private static void clear() {
		for (Page page : PAGES) {
			net.minecraft.client.render.platform.GlStateManager.deleteTextures(page.glId);
		}
		PAGES.clear();
		FontRef.forgetGlyphs();
		// Asked for again when next deferred (what was rasterised ahead and not placed yet stays: it needs no page).
		ASKED.clear();
		generation++;
	}
}

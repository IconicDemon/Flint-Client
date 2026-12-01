package com.flintclient.client.platform;

import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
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
 * the scale the face was made for, so text is as crisp as on 26.x, where Minecraft rasterises the same files. Measures as
 * Minecraft's TrueType glyphs do: each glyph's advance, no kerning, the baseline 7 units under the text's top. Platform class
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
	private static final FontRenderContext FRC = new FontRenderContext(null, true, true);
	private static final Map<String, Font> BASE = new HashMap<>();
	private static final List<String> FAILED = new ArrayList<>();
	private static final List<Page> PAGES = new ArrayList<>();
	/** Bumped when the pages are cleared: a run holding glyphs of an older generation looks them up again. */
	private static int generation;
	private static @Nullable BufferedImage scratch;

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

	/** Java's font for {@code ref} at its pixel size; null for Minecraft's font or a file that can't be read. */
	static @Nullable Font font(FontRef ref) {
		if (ref.awt != null || ref.file == null) {
			return ref.awt;
		}
		Font base = base(ref.file);
		if (base != null) {
			ref.awt = base.deriveFont(ref.pixelSize);
		}
		return ref.awt;
	}

	private static @Nullable Font base(String file) {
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

	/** {@code codepoint} in {@code ref} (made the first time). */
	static Glyph glyph(FontRef ref, int codepoint) {
		Glyph known = ref.glyphs.get(codepoint);
		if (known != null) {
			return known;
		}
		Glyph made = make(ref, codepoint);
		ref.glyphs.put(codepoint, made);
		return made;
	}

	private static Glyph make(FontRef ref, int codepoint) {
		Font font = font(ref);
		if (font == null) {
			return new Glyph(0, -1, 0, 0, 0, 0, 0, 0, 0, 0);
		}
		if (!font.canDisplay(codepoint)) {
			Font fallback = base(FALLBACK);
			if (fallback != null && fallback.canDisplay(codepoint)) {
				font = fallback.deriveFont(ref.pixelSize);
			}
		}
		GlyphVector gv = font.createGlyphVector(FRC, Character.toChars(codepoint));
		float advance = gv.getGlyphMetrics(0).getAdvanceX();
		Rectangle box = gv.getPixelBounds(FRC, 0, 0);
		if (box.width <= 0 || box.height <= 0 || Character.isWhitespace(codepoint)) {
			return new Glyph(advance, -1, 0, 0, 0, 0, 0, 0, 0, 0);
		}
		int w = box.width;
		int h = box.height;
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
		int[] argb = rasterise(gv, box);
		Texture.write(page.glId, at[0], at[1], w, h, argb, 0, w);
		return new Glyph(advance, page.glId, box.x, box.y, w, h, at[0] / (float) PAGE, at[1] / (float) PAGE, (at[0] + w) / (float) PAGE,
			(at[1] + h) / (float) PAGE);
	}

	/** The glyph's ink box as white ARGB pixels, its coverage as alpha. */
	private static int[] rasterise(GlyphVector gv, Rectangle box) {
		int w = box.width;
		int h = box.height;
		BufferedImage image = scratch;
		if (image == null || image.getWidth() < w || image.getHeight() < h) {
			image = new BufferedImage(Math.max(w, 64), Math.max(h, 64), BufferedImage.TYPE_INT_ARGB);
			scratch = image;
		}
		Graphics2D g = image.createGraphics();
		g.setComposite(java.awt.AlphaComposite.Clear);
		g.fillRect(0, 0, w, h);
		g.setComposite(java.awt.AlphaComposite.SrcOver);
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
		g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		g.setColor(java.awt.Color.WHITE);
		g.drawGlyphVector(gv, -box.x, -box.y);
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
		generation++;
	}
}

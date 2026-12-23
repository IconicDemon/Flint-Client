package com.flintclient.client.platform;

import java.util.HashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * A font as the engine names it, on Minecraft 1.8.9: Minecraft's own bitmap font ({@link #MINECRAFT}), or one of Flint's bundled
 * TrueType faces at one size, rasterised for one pixel scale ({@link #bundled}). 1.8.9's font renderer can't draw TrueType
 * faces, so Flint draws them itself ({@link TrueTypeText}): with the font setting on Flint's own typeface ({@code render.UiFont}),
 * its screens show the same Nunito Sans as on every other line. Platform class (see {@link Clock}). Render thread.
 */
public final class FontRef {
	/** Minecraft's own (bitmap) font. */
	public static final FontRef MINECRAFT = new FontRef(null, null, 0, 0, 1, false);
	private static final Map<String, FontRef> BUNDLED = new HashMap<>();

	/** Its name ({@link #bundled}), or null for Minecraft's font. */
	private final @Nullable String name;
	/** The bundled file ({@code assets/flintclient/font/<file>}), or null for Minecraft's font. */
	final @Nullable String file;
	/** Its size in GUI units. */
	private final float size;
	/** Drawn in dark ink: coverage raised as each glyph is rasterised ({@link TrueTypeText#DARK_INK}). */
	final boolean dark;
	private @Nullable FontRef darkFace;
	/** The em in pixels it is rasterised at: its size in GUI units times {@link #oversample}. */
	final float pixelSize;
	/** Pixels per GUI unit it is rasterised for. */
	final int oversample;
	/** Its glyphs, made the first time each is measured or drawn ({@link TrueTypeText}). */
	final Map<Integer, TrueTypeText.Glyph> glyphs = new HashMap<>();
	/** Java's font at {@link #pixelSize}, made when first needed ({@link TrueTypeText#font}). */
	java.awt.@Nullable Font awt;

	private FontRef(@Nullable String name, @Nullable String file, float size, float pixelSize, int oversample, boolean dark) {
		this.name = name;
		this.file = file;
		this.size = size;
		this.dark = dark;
		this.pixelSize = pixelSize;
		this.oversample = Math.max(1, oversample);
	}

	/**
	 * A bundled face: {@code file} (a TrueType file in Flint's assets) at {@code size} GUI units, rasterised for
	 * {@code oversample} pixels per unit, named {@code name} (one object per name). Render thread.
	 */
	public static FontRef bundled(String name, String file, float size, int oversample) {
		return bundled(name, file, size, oversample, false);
	}

	private static FontRef bundled(String name, String file, float size, int oversample, boolean dark) {
		FontRef known = BUNDLED.get(name);
		if (known == null) {
			known = new FontRef(name, file, size, pixelSize(size, oversample), oversample, dark);
			BUNDLED.put(name, known);
		}
		return known;
	}

	/**
	 * This face for dark ink on a light surface: the same glyphs with their coverage raised, as 26.x raises them
	 * ({@code platform.FontGamma} there); this font itself for Minecraft's font or a dark face already. Render thread.
	 */
	public FontRef dark() {
		if (darkFace == null) {
			darkFace = name == null || file == null || dark ? this : bundled(name + "_d", file, size, oversample, true);
		}
		return darkFace;
	}

	/**
	 * The em in whole pixels for {@code size} GUI units at {@code oversample} pixels per unit, as Minecraft sizes its TrueType
	 * faces on 26.x (FreeType at the rounded pixel size): the hinting is made for whole pixel sizes, and the two lines draw
	 * the same glyphs. Pure.
	 */
	static float pixelSize(float size, int oversample) {
		return Math.max(1, Math.round(size * Math.max(1, oversample)));
	}

	/** Every face forgets its glyphs (their pages were freed, {@link TrueTypeText}). */
	static void forgetGlyphs() {
		for (FontRef ref : BUNDLED.values()) {
			ref.glyphs.clear();
		}
	}

	/** Whether this is one of Flint's TrueType faces that can be drawn (its file read); false for Minecraft's font. */
	boolean trueType() {
		return file != null && TrueTypeText.font(this) != null;
	}
}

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
	public static final FontRef MINECRAFT = new FontRef(null, 0, 1);
	private static final Map<String, FontRef> BUNDLED = new HashMap<>();

	/** The bundled file ({@code assets/flintclient/font/<file>}), or null for Minecraft's font. */
	final @Nullable String file;
	/** The em in pixels it is rasterised at: its size in GUI units times {@link #oversample}. */
	final float pixelSize;
	/** Pixels per GUI unit it is rasterised for. */
	final int oversample;
	/** Its glyphs, made the first time each is measured or drawn ({@link TrueTypeText}). */
	final Map<Integer, TrueTypeText.Glyph> glyphs = new HashMap<>();
	/** Java's font at {@link #pixelSize}, made when first needed ({@link TrueTypeText#font}). */
	java.awt.@Nullable Font awt;

	private FontRef(@Nullable String file, float pixelSize, int oversample) {
		this.file = file;
		this.pixelSize = pixelSize;
		this.oversample = Math.max(1, oversample);
	}

	/**
	 * A bundled face: {@code file} (a TrueType file in Flint's assets) at {@code size} GUI units, rasterised for
	 * {@code oversample} pixels per unit, named {@code name} (one object per name). Render thread.
	 */
	public static FontRef bundled(String name, String file, float size, int oversample) {
		FontRef known = BUNDLED.get(name);
		if (known == null) {
			known = new FontRef(file, size * Math.max(1, oversample), oversample);
			BUNDLED.put(name, known);
		}
		return known;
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

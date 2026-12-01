package com.flintclient.client.platform;

import org.jspecify.annotations.Nullable;

/**
 * A piece of text prepared by a {@link TextEngine} for measuring and drawing ({@link Frame#text}), on Minecraft 1.8.9: in
 * Minecraft's font, or in one of Flint's TrueType faces ({@link TrueTypeText}). Platform class (see {@link Clock}).
 */
public final class TextRun {
	final String text;
	/** Every character is on the font's ASCII page (drawn by Flint's own batched quads); otherwise Minecraft draws it. */
	final boolean simple;
	/** The TrueType face it is in, or null for Minecraft's font. */
	final @Nullable FontRef face;
	/** Its code points (a TrueType run). */
	final int[] codepoints;
	/** Their glyphs, as of {@link #madeIn} (looked up again after the glyph pages were cleared). */
	TrueTypeText.Glyph[] glyphs;
	int madeIn;
	/** Its advance in GUI units (a TrueType run). */
	final float width;

	TextRun(String text, boolean simple) {
		this.text = text;
		this.simple = simple;
		this.face = null;
		this.codepoints = new int[0];
		this.glyphs = new TrueTypeText.Glyph[0];
		this.width = 0;
	}

	/** {@code text} in the TrueType face {@code face}. */
	TextRun(String text, FontRef face) {
		this.text = text;
		this.simple = false;
		this.face = face;
		this.codepoints = text.codePoints().toArray();
		this.glyphs = new TrueTypeText.Glyph[codepoints.length];
		float advance = 0;
		for (int i = 0; i < codepoints.length; i++) {
			glyphs[i] = TrueTypeText.glyph(face, codepoints[i]);
			advance += glyphs[i].advance;
		}
		this.madeIn = TrueTypeText.generation();
		this.width = advance / face.oversample;
	}

	/** Its glyphs now (made again if the pages were cleared since). */
	TrueTypeText.Glyph[] glyphs() {
		if (madeIn != TrueTypeText.generation() && face != null) {
			for (int i = 0; i < codepoints.length; i++) {
				glyphs[i] = TrueTypeText.glyph(face, codepoints[i]);
			}
			madeIn = TrueTypeText.generation();
		}
		return glyphs;
	}

	public String text() {
		return text;
	}
}

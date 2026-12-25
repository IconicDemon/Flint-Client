package com.flintclient.client.render;

import com.flintclient.client.FlintLog;
import com.flintclient.client.platform.FontRef;
import java.util.ArrayList;
import java.util.List;

/**
 * One of Flint's bundled typefaces at a size of the caller's choosing, for text that scales in steps
 * (HUD modules at 0.75×, 1.25×, ...). Like the {@link FlintFonts} roles it is rasterised once per pixel
 * scale, so it stays crisp: the font {@code flintclient:scaled_<file>_<size×100>_<scale>} is registered
 * with the same names {@code FontManagerMixin} resolves, and its font set is only created when it is
 * first drawn.
 *
 * <p>Every size asked for is a face of its own (rounded to {@value #STEPS_PER_UNIT} steps per unit): a caller always gets its
 * own size, never another's. A face costs nothing until it is drawn; each pixel scale it is drawn at is a font set (a glyph
 * table and texture). Text whose size follows the window (the Right Shift menu's types, its tooltips) asks through
 * {@link #atPixels}: its em in whole pixels at the scale it is drawn at, the size Minecraft's TrueType provider rasterises
 * anyway (FreeType at round(size × oversample) pixels on 1.21.x and 26.x; 1.8.9's TrueTypeText the same), so window and Menu
 * sizes whose text rounds alike share one face and a session of resizes makes few. Callers keep the face they get (looking
 * one up is for set-up, not every frame). Render thread.
 */
public final class ScaledFont implements FontFace {
	/**
	 * Faces made in one session past which the log says so, once (nothing changes: each still gets its own size). The callers
	 * sized from the window ask by whole pixels ({@link #atPixels}), so a session of resizes stays far below it.
	 */
	public static final int NOTE_FACES = 512;
	/** Sizes are rounded to 1/20 of a unit. */
	public static final int STEPS_PER_UNIT = 20;
	private static final float MIN_SIZE = 0.5F;
	private static final float MAX_SIZE = 64.0F;
	private static final List<ScaledFont> FACES = new ArrayList<>();
	/**
	 * The faces only text sized from the window has asked for ({@link #atPixels}): kept out of {@link #FACES}, which holds the
	 * sizes asked for as such (the HUD's, the editor's, exact menu sizes), so whatever prepares those for a screen doesn't also
	 * take every window and Menu size the session has passed through. A face asked for by size as well moves to {@link #FACES}.
	 */
	private static final List<ScaledFont> WINDOW_FACES = new ArrayList<>();
	/** Fonts handed out so far (a face at one pixel scale: a font set of its own once drawn), for the QA count. */
	private static int fontsMade;

	private final String file;
	private final String stem;
	/** The size in hundredths of a unit (its name and its identity). */
	private final int hundredths;
	private final float size;
	private final float capHeight;
	private final FlintFonts.Coverage coverage;
	private final FontRef[] perScale = new FontRef[FlintFonts.MAX_SCALE + 1];
	/** The same in the font setting's other faces (Space Grotesk or Sora for Poppins, by {@link UiFont#faceKey}), when chosen. */
	private final FontRef[][] perScaleShown = new FontRef[3][FlintFonts.MAX_SCALE + 1];

	private ScaledFont(String file, int hundredths, float capHeight, FlintFonts.Coverage coverage) {
		this.file = file;
		this.stem = stemOf(file);
		this.hundredths = hundredths;
		this.size = hundredths / 100.0F;
		this.capHeight = capHeight;
		this.coverage = coverage;
	}

	/** {@code like}'s typeface (file, cap height, character coverage) at {@code size} units. */
	public static ScaledFont of(FlintFonts like, float size) {
		return of(like.file(), like.capHeight, like.coverage(), size);
	}

	/**
	 * {@code like}'s typeface at exactly {@code size} units, as {@link #of} (which gives no caller another size): text drawn at a
	 * fractional scale (TextLine#atScale) must be its own size to line up with what it was laid out for.
	 */
	public static ScaledFont exact(FlintFonts like, float size) {
		return of(like, size);
	}

	/** This face's typeface at exactly {@code size} units (as {@link #exact}). */
	public ScaledFont resized(float size) {
		return of(file, capHeight, coverage, size);
	}

	/**
	 * The face of {@code file} at {@code size}: the one made already, else a new one. Never another size's (12-22, H2: past 64
	 * faces the nearest old size was handed out, so after a few window resizes the menu's text was drawn at another window's
	 * size); the callers sized from the window keep the faces few instead ({@link #atPixels}).
	 */
	private static ScaledFont of(String file, float capHeight, FlintFonts.Coverage coverage, float size) {
		int hundredths = quantise(size);
		ScaledFont made = find(FACES, file, hundredths);
		if (made != null) {
			return made;
		}
		made = find(WINDOW_FACES, file, hundredths);
		if (made != null) {
			WINDOW_FACES.remove(made);
			FACES.add(made);
			return made;
		}
		noteCount();
		ScaledFont face = new ScaledFont(file, hundredths, capHeight, coverage);
		FACES.add(face);
		return face;
	}

	/**
	 * Every face made so far (the HUD's sizes, the editor's), a copy: the menu readying prepares their fonts at a screen's
	 * scale before it paints the screen, so none is made on the spot then. Render thread.
	 */
	public static List<ScaledFont> faces() {
		return List.copyOf(FACES);
	}

	/** {@code like} enlarged by {@code factor} (a HUD scale step). */
	public static ScaledFont scaled(FlintFonts like, float factor) {
		return of(like, like.size * factor);
	}

	/** A size in hundredths of a unit, rounded to the nearest {@link #STEPS_PER_UNIT step} and kept in range. */
	static int quantise(float size) {
		float clamped = Math.clamp(size, MIN_SIZE, MAX_SIZE);
		return Math.round(clamped * STEPS_PER_UNIT) * (100 / STEPS_PER_UNIT);
	}

	/**
	 * {@code like}'s typeface at {@code size} units for text drawn at {@code scale} pixels per unit, its em rounded to the whole
	 * pixel it is rasterised at there ({@link #wholePixels}): the same glyphs as {@code of(like, size)} drawn at that scale, and
	 * one face for every size that rounds to the same pixels. For text sized from the window (the menu's types, its tooltips),
	 * so a session of window and Menu size changes makes a few faces, not a new set per window size. A face made here is kept
	 * apart from those asked for by size ({@link #WINDOW_FACES}) until one of those asks for it too.
	 */
	public static ScaledFont atPixels(FlintFonts like, float size, float scale) {
		String file = like.file();
		int hundredths = quantise(wholePixels(size, scale));
		ScaledFont face = find(FACES, file, hundredths);
		if (face == null) {
			face = find(WINDOW_FACES, file, hundredths);
		}
		if (face == null) {
			noteCount();
			face = new ScaledFont(file, hundredths, like.capHeight, like.coverage());
			WINDOW_FACES.add(face);
		}
		return face;
	}

	private static ScaledFont find(List<ScaledFont> faces, String file, int hundredths) {
		for (int i = 0; i < faces.size(); i++) {
			ScaledFont face = faces.get(i);
			if (face.hundredths == hundredths && face.file.equals(file)) {
				return face;
			}
		}
		return null;
	}

	private static void noteCount() {
		if (count() + 1 == NOTE_FACES) {
			FlintLog.LOGGER.info("Flint has made {} scaled font sizes this session (each still drawn at its own size)", NOTE_FACES);
		}
	}

	/**
	 * {@code size} units with its em made the whole number of pixels it is rasterised at, at {@code scale} pixels per unit (at
	 * least one): Minecraft's TrueType provider sizes FreeType's em to {@code round(size × oversample)} pixels (1.21.x, 26.x) and
	 * 1.8.9's TrueTypeText does the same, so the glyphs and their advances are those of {@code size}. The result, rounded to a
	 * step ({@link #quantise}), is still that many pixels at {@code scale} (the step is at most 0.025 units, under half a pixel up
	 * to 19 pixels per unit). {@code size} itself at a scale that isn't positive. Pure.
	 */
	static float wholePixels(float size, float scale) {
		if (!(scale > 0)) {
			return size;
		}
		float drawn = quantise(size) / 100.0F;
		return Math.max(1, Math.round(drawn * scale)) / scale;
	}

	/** The faces made this session. Render thread. */
	public static int count() {
		return FACES.size() + WINDOW_FACES.size();
	}

	/** Of {@link #count}, the faces only text sized from the window has asked for. Render thread. */
	static int windowCount() {
		return WINDOW_FACES.size();
	}

	/** The fonts handed out this session: a face at one pixel scale each, a font set of its own once drawn. Render thread. */
	public static int fontCount() {
		return fontsMade;
	}

	/** The font name for one pixel scale ({@link FontRef#bundled}). */
	static String name(String stem, int hundredths, int scale) {
		return "scaled_" + stem + "_" + hundredths + "_" + scale;
	}

	/** In the font setting's face ({@link UiFont#fileFor}): under Space Grotesk the same weight in that file, named for it. */
	@Override
	public FontRef forScale(int scale) {
		int s = Math.clamp(scale, 1, FlintFonts.MAX_SCALE);
		String shown = UiFont.fileFor(file);
		boolean own = shown.equals(file);
		FontRef[] cache = own ? perScale : perScaleShown[Math.clamp(UiFont.faceKey(), 0, 2)];
		FontRef font = cache[s];
		if (font == null) {
			font = FontRef.bundled(name(own ? stem : stemOf(shown), hundredths, s), shown, size, s);
			cache[s] = font;
			fontsMade++;
		}
		return font;
	}

	@Override
	public String fontFile() {
		return UiFont.fileFor(file);
	}

	private static String stemOf(String file) {
		return file.endsWith(".ttf") ? file.substring(0, file.length() - 4) : file;
	}

	@Override
	public float size() {
		return size;
	}

	@Override
	public float capHeightPx(int scale) {
		return size * capHeight * scale;
	}

	@Override
	public boolean covers(String text) {
		for (int i = 0; i < text.length(); ) {
			int cp = text.codePointAt(i);
			if (!coverage.covers(cp)) {
				return false;
			}
			i += Character.charCount(cp);
		}
		return true;
	}

	@Override
	public String toString() {
		return stem + "@" + size;
	}
}

package com.flintclient.client.render;

import com.flintclient.client.platform.FontRef;
import java.util.HashMap;
import java.util.Map;

/**
 * Flint's text roles. Minecraft draws TrueType glyphs with nearest filtering, so text is only crisp when
 * a font is rasterised at exactly the GUI scale (its "oversample"). Each role therefore gets a font per
 * GUI scale, named {@code flintclient:<role>_<scale>} ({@link FontRef#bundled}): only the scale in use costs anything.
 */
public enum FlintFonts implements FontFace {
	/**
	 * Button labels and body text. 1.0.9: every role is Poppins, the Flint app's face (Medium for text, SemiBold for emphasis, Bold
	 * for the heaviest; cap height 697 of 1000), so the game's menus and the app read as one product.
	 */
	LABEL("label", "poppins-medium.ttf", 4.6F, 0.697F, Coverage.INTER),
	/** Emphasised labels: the username, card titles, STORE and QUIT GAME. */
	STRONG("strong", "poppins-semibold.ttf", 4.6F, 0.697F, Coverage.INTER),
	/** Secondary text: version line, card body, tooltips. */
	SMALL("small", "poppins-medium.ttf", 3.6F, 0.697F, Coverage.INTER),
	/** Small emphasised text: shortcut slots. */
	SMALL_BOLD("smallbold", "poppins-semibold.ttf", 3.6F, 0.697F, Coverage.INTER),
	/** Tiny tracked capitals: the "WHAT'S NEW" heading. */
	CAPS("caps", "poppins-semibold.ttf", 2.9F, 0.697F, Coverage.INTER),
	/** Page titles. */
	HEADING("heading", "poppins-bold.ttf", 7.0F, 0.697F, Coverage.INTER),
	/** The FLINT wordmark (Outfit Bold). */
	WORDMARK("wordmark", "outfit-bold.ttf", 8.0F, 0.7F, Coverage.LATIN1),
	/** The Right Shift menu's quiet text: Nunito Sans Bold (700), for notes and captions. */
	UI("ui", "poppins-medium.ttf", 6.0F, 0.697F, Coverage.INTER),
	/** Nunito Sans Bold (700): the menu's body text, names, descriptions. */
	UI_SEMI("uisemi", "poppins-medium.ttf", 6.0F, 0.697F, Coverage.INTER),
	/** Nunito Sans ExtraBold (800): setting labels, chips, buttons. */
	UI_BOLD("uibold", "poppins-semibold.ttf", 6.0F, 0.697F, Coverage.INTER),
	/** Nunito Sans Black (900): titles, tabs, the header. */
	UI_HEAVY("uiheavy", "poppins-semibold.ttf", 6.0F, 0.697F, Coverage.INTER),
	/** Nunito Sans Black (900): section titles and the tabs' names. */
	UI_BLACK("uiblack", "poppins-bold.ttf", 6.0F, 0.697F, Coverage.INTER),
	/** Poppins Regular (400), the Flint app's face: the 1.0.9 kit's body text ({@code ui.kit.ds.DsType}). */
	KIT_REGULAR("kitregular", "poppins-regular.ttf", 7.5F, 0.697F, Coverage.INTER),
	/** Poppins Medium (500): the kit's labels, controls, captions. */
	KIT_MEDIUM("kitmedium", "poppins-medium.ttf", 7.5F, 0.697F, Coverage.INTER),
	/** Poppins SemiBold (600): the kit's titles and emphasis. */
	KIT_SEMIBOLD("kitsemibold", "poppins-semibold.ttf", 7.5F, 0.697F, Coverage.INTER),
	/** Medium (500) in the font setting's face ({@link UiFont}): the title screen's links, tooltips, corner lines, "Client". */
	TITLE_MEDIUM("titlemedium", "poppins-medium.ttf", 7.5F, 0.697F, Coverage.INTER),
	/** SemiBold (600) in the font setting's face: the title screen's button words. */
	TITLE_SEMIBOLD("titlesemibold", "poppins-semibold.ttf", 7.5F, 0.697F, Coverage.INTER),
	/** SemiBold (600) in the font setting's face: "Flint" in the launcher's wordmark ({@code .wordmark}: display face, 600). */
	TITLE_BOLD("titlebold", "poppins-semibold.ttf", 7.5F, 0.697F, Coverage.INTER);

	/** Highest GUI scale with its own rasterisation (larger scales reuse it, slightly enlarged). */
	public static final int MAX_SCALE = 16;
	/** Minecraft places a glyph's baseline this many GUI units below the text position. */
	public static final float BASELINE = 7.0F;

	private final String id;
	private final String file;
	/** Em size in GUI units. */
	public final float size;
	/** Cap height as a fraction of the em. */
	public final float capHeight;
	private final Coverage coverage;
	private final Map<Integer, FontRef> perScale = new HashMap<>();

	FlintFonts(String id, String file, float size, float capHeight, Coverage coverage) {
		this.id = id;
		this.file = file;
		this.size = size;
		this.capHeight = capHeight;
		this.coverage = coverage;
	}

	/**
	 * Render thread (the per-scale names are cached unsynchronised). In the font setting's face ({@link UiFont#fileFor}): under
	 * Space Grotesk (or Sora, the Old UI's face) the same role and weight in that file, named apart ({@code <role>_g<scale>},
	 * {@code <role>_s<scale>}).
	 */
	@Override
	public FontRef forScale(int guiScale) {
		int scale = Math.clamp(guiScale, 1, MAX_SCALE);
		String shown = UiFont.fileFor(file);
		if (shown.equals(file)) {
			return perScale.computeIfAbsent(scale, s -> FontRef.bundled(id + "_" + s, file, size, s));
		}
		int face = UiFont.faceKey();
		String tag = face == 2 ? "_s" : "_g";
		return perScale.computeIfAbsent(MAX_SCALE * face + scale, k -> FontRef.bundled(id + tag + scale, shown, size, scale));
	}

	@Override
	public float size() {
		return size;
	}

	/**
	 * A role the main menu draws at its own size (prepared ahead by {@code FontPreload} where the engine has one); the Control Center's UI faces
	 * are only ever drawn through {@link ScaledFont} at their own sizes, so preparing them at the base size would be wasted.
	 */
	public boolean menuRole() {
		return compareTo(UI) < 0;
	}

	@Override
	public String fontFile() {
		return UiFont.fileFor(file);
	}

	/** The bundled font file this role uses. */
	String file() {
		return file;
	}

	Coverage coverage() {
		return coverage;
	}

	/** Cap height in pixels at a GUI scale. */
	@Override
	public float capHeightPx(int guiScale) {
		return size * capHeight * guiScale;
	}

	/** True when every character is in the bundled font (Latin, Latin Extended-A/B, punctuation). */
	@Override
	public boolean covers(String text) {
		return text.codePoints().allMatch(coverage::covers);
	}

	/** Which characters a bundled font file has (all are subsets). */
	enum Coverage {
		INTER,
		LATIN1;

		boolean covers(int cp) {
			if (this == LATIN1) {
				return (cp >= 0x20 && cp <= 0x7E) || (cp >= 0xA0 && cp <= 0xFF);
			}
			return (cp >= 0x20 && cp <= 0x24F) || (cp >= 0x2C6 && cp <= 0x2DD) || (cp >= 0x2000 && cp <= 0x206F)
				|| cp == 0x20AC || cp == 0x2122 || (cp >= 0x2190 && cp <= 0x2193) || cp == 0x2212;
		}
	}
}

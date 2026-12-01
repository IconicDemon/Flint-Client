package com.flintclient.client.control.hud.render;

import com.flintclient.client.control.hud.ScaleSteps;
import com.flintclient.client.control.model.HudThemeId;
import com.flintclient.client.platform.FontRef;
import com.flintclient.client.render.FlintFonts;
import com.flintclient.client.render.ScaledFont;
import com.flintclient.client.render.UiFont;
import com.flintclient.client.render.DigitRun;
import com.flintclient.client.render.FontFace;

/**
 * The HUD's typeface: Minecraft's own font ({@link #VANILLA}) in every style and role, drawn at a whole number of
 * pixels per font pixel so it stays pixel-crisp, as the owner asked for all of Flint's in-game text. The styles
 * differ in their panels and shadows ({@link HudStyle}), not their letters. Indexed per style, role and size step so
 * callers keep one face per slot. Render thread.
 */
final class HudFaces {
	static final int VALUE = 0;
	static final int LABEL = 1;
	static final int ROLES = 2;
	static final int STEPS = ScaleSteps.count();
	/** {@code values()} copies its array on every call; this one is read per draw. */
	private static final HudThemeId[] THEMES = HudThemeId.values();
	static final int COUNT = THEMES.length * ROLES * STEPS;
	/** Minecraft's font: an 8-pixel bitmap whose capitals are 7 pixels tall. */
	static final FontFace VANILLA = new VanillaFace();

	/**
	 * The HUD's faces in Flint's one font setting ({@link UiFont}, the Flint app's Settings › Appearance › Font), one per style
	 * (its texts differ: "FPS", "FPS:", "fps"), so a change of font there changes every HUD module at once. A {@link ScaledFont}
	 * of Flint's UI face sized so its capitals are 7 units, as Minecraft's: with the Minecraft font chosen it is drawn as
	 * Minecraft's font at the HUD's own pixel scale (pixel for pixel as before), with Flint's or the gothic face it is that face
	 * at the same cap height ({@code PixelFace#shown}, {@code TextLine}). {@link HudPen} draws every HUD text in these.
	 */
	static final int UI = COUNT;
	/** Every face index, the font setting's included. */
	static final int TOTAL = COUNT + THEMES.length;
	static final float UI_SIZE = 7.0F / 0.705F;

	private static final FontFace[] FACES = new FontFace[COUNT];
	private static DigitRun vanillaDigits;
	private static FontFace uiFace;
	/** The UI face's digits per family (Flint's, gothic): a run caches its glyphs per scale in the family it was made in. */
	private static DigitRun uiDigits;
	private static DigitRun gothicDigits;

	private static FontFace uiFace() {
		if (uiFace == null) {
			uiFace = ScaledFont.of(FlintFonts.UI, UI_SIZE);
		}
		return uiFace;
	}

	private HudFaces() {
	}

	/** The index of a style's face for {@code role} at the size step with index {@code stepIndex}. */
	static int index(HudThemeId theme, int role, int stepIndex) {
		return (theme.ordinal() * ROLES + role) * STEPS + Math.clamp(stepIndex, 0, STEPS - 1);
	}

	static HudThemeId theme(int index) {
		return index >= COUNT ? THEMES[index - COUNT] : THEMES[index / (ROLES * STEPS)];
	}

	/** The font setting's face for text in {@code theme} (every role and size step: the pen draws it at the style's scale). */
	static int ui(HudThemeId theme) {
		return UI + theme.ordinal();
	}

	static int role(int index) {
		return index / STEPS % ROLES;
	}

	static float step(int index) {
		return ScaleSteps.step(index % STEPS);
	}

	static FontFace face(int index) {
		if (index >= COUNT) {
			return uiFace();
		}
		FontFace face = FACES[index];
		if (face == null) {
			face = create(index);
			FACES[index] = face;
		}
		return face;
	}

	/** Letter spacing (em) for text in this face. */
	static float tracking(int index) {
		return 0.0F;
	}

	/** Tabular digits in this face (one run for every style and size: it caches each pixel scale). */
	static DigitRun digits(int index) {
		if (index >= COUNT && !UiFont.minecraft()) {
			if (UiFont.gothic()) {
				if (gothicDigits == null) {
					gothicDigits = new DigitRun(uiFace());
				}
				return gothicDigits;
			}
			if (uiDigits == null) {
				uiDigits = new DigitRun(uiFace());
			}
			return uiDigits;
		}
		if (vanillaDigits == null) {
			vanillaDigits = new DigitRun(VANILLA);
		}
		return vanillaDigits;
	}

	private static FontFace create(int index) {
		return VANILLA;
	}

	/**
	 * Minecraft's default font as a {@link FontFace}. It is a bitmap: the size can't change, only how many
	 * screen pixels draw each font pixel (the canvas scale), so it is crisp at whole scales only.
	 */
	private static final class VanillaFace implements FontFace {
		@Override
		public FontRef forScale(int scale) {
			return FontRef.MINECRAFT;
		}

		@Override
		public float size() {
			return 8.0F;
		}

		@Override
		public float capHeightPx(int scale) {
			return 7.0F * scale;
		}

		@Override
		public boolean covers(String text) {
			return true;
		}

		@Override
		public boolean minecraft() {
			return true;
		}

		@Override
		public String toString() {
			return "minecraft:default";
		}
	}
}

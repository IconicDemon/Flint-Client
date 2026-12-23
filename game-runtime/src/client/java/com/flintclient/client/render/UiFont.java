package com.flintclient.client.render;

/**
 * The one font setting for everything Flint draws: Minecraft's own font, or Flint's clean typeface (Nunito Sans, Outfit for the
 * wordmark). It is the Flint app's Settings › Appearance › Font, which the game takes at launch and while it runs
 * ({@code control.ThemeSync}), saved with the menu's theme. Every Flint screen, notice, card and tooltip asks here instead of
 * choosing a font itself:
 *
 * <ul>
 * <li>Outside any screen's own scope the text follows it ({@link PixelFace#everywhere()} starts from it), so the title screen,
 * its cards and dialogs, notices and toasts need nothing of their own.</li>
 * <li>A screen that draws Minecraft's font at a scale of its own (the Right Shift menu's one pixel scale for the window) opens
 * {@link #begin(int)}, which is that scale with the Minecraft font and Flint's faces as themselves with the other.</li>
 * <li>Text laid out once keeps the font it was measured in: {@link #version()} changes with the setting, so layouts (and
 * cached lines, whose cache key is the mode) are made again at once, without a restart.</li>
 * </ul>
 *
 * The HUD follows it too, every module (its faces are {@code HudFaces.ui}; with the Minecraft font chosen it is pixel for pixel
 * Minecraft's own HUD text), and takes a change at once ({@code HudRenderer} asks {@code ThemeSync} each frame).
 *
 * Left alone: Minecraft's own screens and text, labels in the world and on maps, and the icon font. Platform-free. Render thread.
 *
 * <p>Three faces: {@link Family#DEFAULT} (Poppins, the Flint app's "Flint Default"), {@link Family#GROTESK} (Space Grotesk, the
 * app's third font; the same roles, weight for weight, {@link #fileFor}) and {@link Family#MINECRAFT} (Minecraft's pixel font,
 * which takes the {@link PixelFace} road). In 1.0.9 the game follows the app's choice between the two clean faces
 * ({@code control.ThemeSync}, {@link #forLauncher}); the app's Minecraft choice keeps Flint's menus in the clean default face,
 * as the owner ruled no pixel font in Flint's menus (the HUD keeps Minecraft's on its own). Sora (1.0.8) and Gothic (1.0.5 to
 * 1.0.7) were retired; a saved one reads as the default.
 */
public final class UiFont {
	/** The faces Flint can draw in. */
	public enum Family {
		DEFAULT,
		MINECRAFT,
		GROTESK
	}

	/** The bundled files of {@link Family#DEFAULT}'s faces start with this; {@link Family#GROTESK} has one of each weight. */
	private static final String DEFAULT_STEM = "poppins-";
	private static final String GROTESK_STEM = "spacegrotesk-";

	private static volatile Family family = Family.DEFAULT;
	/** Bumped at each change, for layouts measured in the font before it. */
	private static volatile int version;

	private UiFont() {
	}

	/** Whether Flint's text is drawn in Minecraft's font. */
	public static boolean minecraft() {
		return family == Family.MINECRAFT;
	}

	/** The face every Flint screen draws in now. */
	public static Family family() {
		return family;
	}

	/** Makes {@code value} the face; a change lays every Flint screen out again (its metrics differ). */
	public static void setFamily(Family value) {
		if (value != null && family != value) {
			family = value;
			version++;
		}
	}

	/** Makes {@code value} the font setting (true: Minecraft's font, false: Flint's default face); kept for the old callers. */
	public static void set(boolean value) {
		setFamily(value ? Family.MINECRAFT : Family.DEFAULT);
	}

	/** Changes at every change of the setting: a layout made under another number is made again. */
	public static int version() {
		return version;
	}

	/**
	 * The face the game draws Flint's menus in for the Flint app's font id ({@code ui.font} in the launch config, or the game
	 * link's answer): {@code grotesk} is Space Grotesk; {@code default}, {@code minecraft} (no pixel font in Flint's menus in
	 * 1.0.9, and an app whose player never picked a font sends it), the retired {@code sora} and {@code gothic}, an unknown or
	 * missing id are Flint's default face. Pure.
	 */
	public static Family forLauncher(@org.jspecify.annotations.Nullable String id) {
		return id != null && "grotesk".equals(id.trim().toLowerCase(java.util.Locale.ROOT)) ? Family.GROTESK : Family.DEFAULT;
	}

	/**
	 * The bundled file that draws {@code file} (one of {@link Family#DEFAULT}'s, named for its weight: {@code poppins-medium.ttf})
	 * in the current face: the same weight of Space Grotesk under {@link Family#GROTESK}; any other file (the wordmark's Outfit,
	 * the icon font) is itself.
	 */
	public static String fileFor(String file) {
		return fileFor(file, family);
	}

	/** {@link #fileFor(String)} in {@code face}. Pure. */
	static String fileFor(String file, Family face) {
		return face == Family.GROTESK && file.startsWith(DEFAULT_STEM) ? GROTESK_STEM + file.substring(DEFAULT_STEM.length()) : file;
	}

	/**
	 * A number that differs between the clean faces (0 for the default, 1 for Space Grotesk), for caches keyed by a face's
	 * scale that must not hand back text laid out in the other one ({@code TextLine}).
	 */
	public static int faceKey() {
		return family == Family.GROTESK ? 1 : 0;
	}

	/**
	 * Draws (and measures) what follows in the chosen font until {@link #end}: Minecraft's font in {@code minecraftMode}
	 * ({@link PixelFace#BY_SIZE} or one pixel scale for every face), or Flint's faces as themselves. Returns what {@link #end}
	 * takes back.
	 */
	public static int begin(int minecraftMode) {
		return PixelFace.begin(minecraft() ? minecraftMode : PixelFace.OFF);
	}

	/** {@link #begin(int)} with each face in Minecraft's font at the scale nearest its own size. */
	public static int begin() {
		return begin(PixelFace.BY_SIZE);
	}

	public static void end(int was) {
		PixelFace.end(was);
	}
}

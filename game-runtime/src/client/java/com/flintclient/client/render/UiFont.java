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
 * <p>Two faces: {@link Family#DEFAULT} (Nunito Sans) and {@link Family#MINECRAFT} (Minecraft's pixel font, which takes the
 * {@link PixelFace} road). In the game it is always Minecraft's ({@code control.ThemeSync}); the app's own font setting (Flint
 * Default, Minecraft, Sora) is for the app. The Gothic face of 1.0.5 to 1.0.7 was removed in 1.0.8.
 */
public final class UiFont {
	/** The faces Flint can draw in. */
	public enum Family {
		DEFAULT,
		MINECRAFT
	}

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

	/** Makes {@code value} the font setting (true: Minecraft's font, false: Flint's default Nunito); kept for the old callers. */
	public static void set(boolean value) {
		setFamily(value ? Family.MINECRAFT : Family.DEFAULT);
	}

	/** Changes at every change of the setting: a layout made under another number is made again. */
	public static int version() {
		return version;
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

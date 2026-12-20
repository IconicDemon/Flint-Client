package com.flintclient.client.control.fx;

/**
 * Visual Polish: what each line's hooks read, free of Minecraft classes. Set once a tick from the module
 * ({@code Mc263Features.tickOptions}, 1.8.9: {@code mods.VisualPolish}), read on the render thread.
 *
 * <p><b>Sharp textures at a slant</b> is anisotropic filtering of the block atlas: the same filtering OptiFine's "Anisotropic
 * Filtering" option and Minecraft 1.21.11's own "Texture Filtering: Anisotropic" (Video Settings) apply. Up close nothing
 * changes; the ground, walls and roads seen at a slant stay as sharp as Minecraft's texture levels allow instead of turning to
 * mush a few blocks away. It only picks which of the texture's own texels are averaged, so the colours are Minecraft's (no
 * shader, no post effect). While it is on it wins over a texture filter picked in Minecraft's Video Settings (1.21.11 and
 * newer); turned off, Minecraft's choice comes back.
 *
 * <p><b>Even frame pacing</b> ({@link com.flintclient.client.perf.FramePacer}): capped frames evenly spaced and the cap reached
 * exactly (1.21.11 and older wait on whole milliseconds, 26.1 and newer lose the time of every late frame: 229 and 235 FPS at a
 * 240 cap). It follows its own switch, on by default, whether Visual Polish is on or not: a precise frame cap is not a look.
 */
public final class VisualPolish {
	/** The anisotropy steps of the Sharpness setting, in its order. */
	private static final int[] LEVELS = {2, 4, 8, 16};
	/** The anisotropy wanted for the block atlas: 1 = off (Minecraft's own filtering). */
	private static volatile int anisotropy = 1;
	/** The mipmap level-of-detail bias for the block atlas (0: Minecraft's; below 0: a sharper mip level a little sooner). */
	public static final float CRISP_BIAS = -0.5F;
	private static volatile float lodBias;
	/** Clarity's sharpening amount, 0..1 (0: off). */
	private static volatile float clarity;
	/** Render quality's fixed scales, in the option's order (index 0 is Auto: {@link #AUTO}). */
	private static final float[] SCALES = {0F, 1.25F, 1.5F, 2F};
	/** Render quality: Auto (the scale follows the frame rate). */
	private static final AutoScale AUTO = new AutoScale();
	private static volatile boolean auto;
	/** The world's render scale wanted (Render quality), 1 = native. */
	private static volatile float renderScale = 1F;
	/** Whether this Minecraft line draws the world at another scale (set by the line's hook when it is installed). */
	public static volatile boolean renderScaleSupported;
	/** Whether the post pass smooths geometric edges (Anti-aliasing). */
	private static volatile boolean antiAliasing;
	/** Whether the frame cap waits evenly ({@code FramePacer}) instead of in Minecraft 1.21.x's millisecond wait. */
	private static volatile boolean pacing;

	private VisualPolish() {
	}

	/** Applies the module's settings: {@code level} is the Sharpness option's index. */
	public static void configure(boolean on, boolean sharp, int level, boolean evenPacing) {
		configure(on, sharp, level, evenPacing, false);
	}

	/** As above, with <b>Crisper distance</b>: distant blocks keep their detail (a slightly negative mipmap bias). */
	public static void configure(boolean on, boolean sharp, int level, boolean evenPacing, boolean crisp) {
		configure(on, sharp, level, evenPacing, crisp, false, 0);
	}

	/** As above, with <b>Clarity</b> (the whole frame sharpened, {@code strength} 0..100). */
	public static void configure(boolean on, boolean sharp, int level, boolean evenPacing, boolean crisp, boolean clear, int strength) {
		clarity = on && clear ? Math.max(0, Math.min(100, strength)) / 100F : 0;
		antiAliasing = false;
		anisotropy = on && sharp ? levelOf(level) : 1;
		pacing = evenPacing;
		lodBias = on && crisp ? CRISP_BIAS : 0;
	}

	/** As above, with <b>Anti-aliasing</b> (geometric edges smoothed in the same pass). */
	public static void configure(boolean on, boolean sharp, int level, boolean evenPacing, boolean crisp, boolean clear, int strength,
		boolean aa) {
		configure(on, sharp, level, evenPacing, crisp, clear, strength);
		antiAliasing = on && aa;
	}

	/** As above, with <b>Render quality</b> ({@code quality}: the option's index, 0 = native). */
	public static void configure(boolean on, boolean sharp, int level, boolean evenPacing, boolean crisp, boolean clear, int strength,
		boolean aa, int quality) {
		configure(on, sharp, level, evenPacing, crisp, clear, strength, aa);
		int index = Math.max(0, Math.min(SCALES.length - 1, quality));
		boolean nowAuto = on && index == 0;
		if (nowAuto && !auto) {
			AUTO.reset();
		}
		auto = nowAuto;
		renderScale = !on ? 1F : nowAuto ? AUTO.scale() : SCALES[index];
	}

	/**
	 * Before each drawn world frame (the line's Render quality hook): with Auto, the scale for it from the frame rate
	 * ({@code frameNanos} since the last world frame) and the frame rate to keep ({@link AutoScale#target}).
	 */
	public static void autoFrame(long now, long frameNanos, int targetFps, long gpuNanos) {
		autoFrame(now, frameNanos, targetFps, gpuNanos, Float.NaN, Float.NaN);
	}

	/** As above, with the camera's {@code yaw} and {@code pitch} (degrees): Auto never changes scale while the view turns. */
	public static void autoFrame(long now, long frameNanos, int targetFps, long gpuNanos, float yaw, float pitch) {
		if (auto) {
			renderScale = AUTO.update(now, frameNanos, targetFps, gpuNanos, yaw, pitch);
		}
	}

	/** A line that runs Render quality itself (1.8.9's own Visual Polish): its mode and scale now, for the card. */
	public static void reportScale(boolean isAuto, float scale) {
		renderScaleSupported = true;
		auto = isAuto;
		renderScale = scale;
	}

	/** Render quality's Auto choice as the card shows it: "Auto 1.5x" while Auto draws the world (its scale now), else "Auto". */
	public static String autoLabel() {
		if (!auto || !renderScaleSupported) {
			return "Auto";
		}
		float s = renderScale();
		return "Auto " + (s == (int) s ? String.valueOf((int) s) : String.valueOf(s)) + "x";
	}

	/** The scale Render quality will draw at next: Auto's coming change (its target made ahead), else the scale now. */
	public static float upcomingScale() {
		return !renderScaleSupported ? 1F : auto ? AUTO.upcoming() : renderScale;
	}

	/** Whether Render quality Auto is on now (Visual Polish on, Auto chosen): only then is the frame rate to keep asked for. */
	public static boolean autoActive() {
		return auto;
	}

	/** Whether Visual Polish draws the world larger at all now (on, with Auto or a fixed scale); off frees the 2x target. */
	public static boolean renderScaleWanted() {
		return renderScaleSupported && (auto || renderScale > 1F);
	}

	/** QA: Render quality's state now. */
	public static String qaRenderQuality() {
		return (auto ? "auto " + AUTO.describe() : "fixed") + " scale=" + renderScale();
	}

	/** The world's render scale now (1: native, also on a line that can't draw at another scale). */
	public static float renderScale() {
		return renderScaleSupported ? renderScale : 1F;
	}

	/** Whether Anti-aliasing is on now. */
	public static boolean antiAliasing() {
		return antiAliasing;
	}

	/** Clarity's amount now, 0..1 (0: off). */
	public static float clarity() {
		return clarity;
	}

	/** The block atlas's mipmap bias Flint wants (0: Minecraft's own). */
	public static float lodBias() {
		// Drawn at a larger scale, every texture would pick a mip level log2(scale) sharper than at the window's size and the
		// resolve couldn't average that detail away (distant terrain would shimmer): the same levels as native instead.
		float scale = renderScale();
		return scale > 1F ? lodBias + (float) (Math.log(scale) / Math.log(2)) : lodBias;
	}

	/** Whether Flint paces the frame cap ({@code FramePacer}): the Even frame pacing switch alone (on by default). */
	public static boolean pacing() {
		return pacing;
	}

	/** The anisotropy for the Sharpness option at {@code index} (out of range: the nearest step). */
	public static int levelOf(int index) {
		return LEVELS[Math.max(0, Math.min(LEVELS.length - 1, index))];
	}

	/** The block atlas's anisotropy Flint wants (1: none, Minecraft's own filtering). */
	public static int anisotropy() {
		return anisotropy;
	}

	/** {@code wanted} within what the graphics card allows ({@code max} below 2: no anisotropic filtering at all, so 1). */
	public static int clamp(int wanted, float max) {
		return max < 2 ? 1 : Math.max(1, Math.min(wanted, (int) max));
	}
}

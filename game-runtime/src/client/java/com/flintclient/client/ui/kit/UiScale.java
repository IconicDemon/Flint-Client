package com.flintclient.client.ui.kit;

/**
 * The kit's interface scale (whole pixels per UI unit). Kit screens don't follow Minecraft's GUI scale: the
 * automatic scale is chosen from the window itself, {@code clamp(floor(min(pxW / 600, pxH / 340)), 1, 8)}, so a
 * screen is always roughly 600 to 1200 units wide (1080p gives 3, 1440p and 2560×1600 give 4, 1280×720 gives
 * 2). The "Interface size" setting moves it one step down or up; then it is limited so the screen still has at
 * least the screen's minimum layout ({@code minW × minH} units). If even scale 1 can't give that, it is 1. Pure,
 * for tests.
 */
public final class UiScale {
	/** Window pixels per unit of width and of height for the automatic scale. */
	public static final int AUTO_WIDTH = 600;
	public static final int AUTO_HEIGHT = 340;
	public static final int MAX = 8;

	private UiScale() {
	}

	/** The largest whole scale at which {@code minW × minH} units fit {@code windowW × windowH} pixels (0 if none). */
	public static int fit(int windowW, int windowH, int minW, int minH) {
		if (minW <= 0 || minH <= 0) {
			return Integer.MAX_VALUE;
		}
		return Math.max(0, Math.min(windowW / minW, windowH / minH));
	}

	/** The automatic scale for a window of {@code windowW × windowH} pixels. */
	public static int automatic(int windowW, int windowH) {
		return Math.clamp(Math.min(windowW / AUTO_WIDTH, windowH / AUTO_HEIGHT), 1, MAX);
	}

	/**
	 * Framebuffer pixels per window point: 2 on a Retina Mac (and a scaled Wayland desktop), 1 where the window is measured in
	 * pixels (Windows, X11). From 1 to 4. Pure.
	 */
	public static float backing(int framebufferW, int screenW) {
		if (framebufferW <= 0 || screenW <= 0) {
			return 1;
		}
		return Math.clamp((float) framebufferW / screenW, 1.0F, 4.0F);
	}

	/**
	 * {@link #backing} where the window system can make it more than 1. On Windows a window is measured in pixels at every
	 * display scaling, so it is 1 there whatever the two sizes say: GLFW reports a resize to the framebuffer before the window
	 * size, and in between the sizes read as new / old (2560 / 1279 = 2.0 on a maximise), which looked like a Retina screen and
	 * laid Flint's menus out at Minecraft's GUI scale, then drew them at their own (the black bars at the right and bottom). Pure.
	 */
	public static float backing(boolean windows, int framebufferW, int screenW) {
		return windows ? 1.0F : backing(framebufferW, screenW);
	}

	/**
	 * Flint's sizes are designed in pixels of an ordinary screen. On a high-density framebuffer ({@code backing} above 1) each
	 * pixel is half the size or less, so a scale chosen from the pixel count alone drew Flint's UI at a fraction of Minecraft's
	 * GUI (which counts the same pixels with no cap). There a scale is raised to Minecraft's own GUI scale {@code guiScale}, as
	 * far as the layout still fits ({@code fit}, the largest scale that fits the window). Anywhere else nothing changes. Pure.
	 */
	public static int hiDpi(int design, int guiScale, float backing, int fit) {
		if (backing <= 1.01F) {
			return design;
		}
		return Math.max(design, Math.min(guiScale, Math.max(1, fit)));
	}

	/** {@link #hiDpi(int, int, float, int)} for a fractional scale. Pure. */
	public static float hiDpi(float design, int guiScale, float backing, float fit) {
		if (backing <= 1.01F) {
			return design;
		}
		return Math.max(design, Math.min(guiScale, Math.max(1.0F, fit)));
	}

	/**
	 * {@link #compute} on a framebuffer of {@code backing} pixels per point, at Minecraft's GUI scale {@code guiScale}: on a
	 * high-density one at least that GUI scale (moved by {@code delta}) where the minimum layout fits ({@link #hiDpi}). Pure.
	 */
	public static int compute(int delta, int windowW, int windowH, int minW, int minH, int guiScale, float backing) {
		int design = compute(delta, windowW, windowH, minW, minH);
		int fit = Math.min(MAX, Math.max(1, fit(windowW, windowH, minW, minH)));
		return hiDpi(design, Math.max(1, guiScale + delta), backing, fit);
	}

	/**
	 * Window pixels of height per unit at scale 1 on Flint's own screens (the 1.0.9 kit: title, Right Shift, Store, Library,
	 * Social, the pause strip, Flint dialogs): a 1080-pixel window draws at 2, the mockups 1:1.
	 */
	public static final int FLINT_HEIGHT = 540;
	/** The Interface size setting on Flint's own screens: Smaller and Larger are these times the automatic size. */
	public static final float SMALLER = 0.85F;
	public static final float LARGER = 1.15F;
	/** The smallest automatic scale for Flint's screens while their minimum layout fits at it ({@link #flint}). */
	public static final float LEGIBLE = 1.5F;

	/** {@code scale} on Flint's crisp half steps (1, 1.5, 2, 2.5, 3 ...): the nearest one. Pure. */
	public static float halfStep(float scale) {
		return Math.round(scale * 2.0F) / 2.0F;
	}

	/** The largest half step at which {@code minW × minH} units fit {@code windowW × windowH} pixels ({@link #MAX} with no minimum). Pure. */
	public static float fitHalf(int windowW, int windowH, int minW, int minH) {
		if (minW <= 0 || minH <= 0) {
			return MAX;
		}
		return (float) Math.floor(Math.min((float) windowW / minW, (float) windowH / minH) * 2.0F) / 2.0F;
	}

	/** The Interface size step {@code delta} (-1, 0, +1) as a factor on Flint's own screens. Pure. */
	public static float sizeFactor(int delta) {
		return delta < 0 ? SMALLER : delta > 0 ? LARGER : 1.0F;
	}

	/**
	 * Flint's own screens' scale: from the window's HEIGHT, never Minecraft's GUI scale, so a page takes the same share of any
	 * screen whatever the GUI scale (Auto at 1080p is 4, which drew everything twice too big; a 4K screen left at GUI 2 drew it
	 * at half size). {@code windowH / 540}, times the Interface size factor, on the nearest half step, at least 1, then lowered by
	 * half steps only where the screen's minimum layout ({@code minW × minH} units) wouldn't fit. 720p 1.5, 1080p 2, 1440p 2.5,
	 * 2160p 4; a Retina window counts its real pixels, so it lands at the same physical size. Pure.
	 */
	public static float flint(int delta, int windowW, int windowH, int minW, int minH) {
		return flint(delta, windowW, windowH, minW, minH, 1.0F);
	}

	/**
	 * {@link #flint(int, int, int, int, int)} on a framebuffer of {@code backing} pixels per point (a Retina Mac: 2; Wayland at
	 * 150 %: 1.5; Windows always 1): the legible least counts POINTS there, so a small window's text is the same physical size
	 * as on an ordinary screen (854 x 480 points on a Retina Mac draws at 3, as 854 x 480 pixels draws at 1.5). A large window
	 * is unchanged (its height already asks for more). Pure.
	 */
	public static float flint(int delta, int windowW, int windowH, int minW, int minH, float backing) {
		float wanted = Math.max(1.0F, halfStep(windowH * sizeFactor(delta) / FLINT_HEIGHT));
		if (delta >= 0) {
			// Small windows (854 x 480, 1920 x 600): never under LEGIBLE while the minimum layout fits at it. At 1 the text is about
			// 6 to 7 pixels, half the size of Minecraft's own GUI there. Smaller, chosen by the player, may still go to 1.
			wanted = Math.max(halfStep(LEGIBLE * Math.max(1.0F, backing)), wanted);
		}
		float fit = Math.max(1.0F, fitHalf(windowW, windowH, minW, minH));
		return Math.min(MAX, Math.min(wanted, fit));
	}

	/** How many columns of at least {@code minWidth} units, {@code gap} apart, fit {@code width}: from 1 to {@code max}. Pure. */
	public static int columns(float width, float minWidth, float gap, int max) {
		if (minWidth <= 0) {
			return Math.max(1, max);
		}
		return Math.clamp((int) ((width + gap) / (minWidth + gap)), 1, Math.max(1, max));
	}

	/** The scale for the window with the interface size step {@code delta} (-1, 0, +1), keeping the minimum layout. */
	public static int compute(int delta, int windowW, int windowH, int minW, int minH) {
		int fit = Math.max(1, fit(windowW, windowH, minW, minH));
		return Math.clamp(automatic(windowW, windowH) + delta, 1, Math.min(MAX, fit));
	}
}

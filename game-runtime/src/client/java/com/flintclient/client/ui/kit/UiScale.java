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

	/** The scale for the window with the interface size step {@code delta} (-1, 0, +1), keeping the minimum layout. */
	public static int compute(int delta, int windowW, int windowH, int minW, int minH) {
		int fit = Math.max(1, fit(windowW, windowH, minW, minH));
		return Math.clamp(automatic(windowW, windowH) + delta, 1, Math.min(MAX, fit));
	}
}

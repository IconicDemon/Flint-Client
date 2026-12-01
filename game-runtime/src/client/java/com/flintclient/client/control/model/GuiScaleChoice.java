package com.flintclient.client.control.model;

/**
 * The GUI Scale module's choices and how they turn into the scale Minecraft actually draws at. Minecraft's own GUI scale is a
 * whole number; this adds the half steps 1.5, 2.5 and 3.5 (as Better GUI Scale does), so the HUD and menus can sit between two
 * whole sizes. The value is a number of window pixels per GUI unit.
 *
 * <p>A chosen scale is never used larger than the window can hold: Minecraft keeps its GUI at least 320 units wide and 240 tall
 * ({@link #MIN_W} × {@link #MIN_H}), and a scale that would make it smaller than that is clamped down to the largest step that
 * still fits. Auto uses the largest step that fits. This is Minecraft's own {@code Window.calculateScale} rule, with half steps
 * allowed, so the client resolution never overflows (the menu and HUD never run off the screen). Pure, for tests.
 */
public final class GuiScaleChoice {
	/** Minecraft keeps the GUI at least this many units wide and tall; a scale that would shrink it below this is clamped down. */
	public static final int MIN_W = 320;
	public static final int MIN_H = 240;

	/** The module's choices, in order: Auto, then whole and half steps. Index 0 is Auto (value 0). */
	private static final String[] KEYS = {"auto", "1", "1.5", "2", "2.5", "3", "3.5", "4", "5"};
	private static final String[] LABELS = {"Auto", "1", "1.5", "2", "2.5", "3", "3.5", "4", "5"};
	/** The scale each choice asks for (Auto: 0). Index-aligned with {@link #KEYS}. */
	private static final double[] VALUES = {0, 1, 1.5, 2, 2.5, 3, 3.5, 4, 5};
	/** The scale steps, largest first, that a request or Auto can be clamped down to (never Auto itself). */
	private static final double[] STEPS = {5, 4, 3.5, 3, 2.5, 2, 1.5, 1};
	/** The default choice: "3", as Minecraft's own default fits most windows. */
	public static final int DEFAULT_INDEX = 5;
	/** Only Minecraft's own whole scales, for a line that can't draw at a fraction (1.8.9): Auto, 1, 2, 3, 4, 5. */
	private static final String[] WHOLE_KEYS = {"auto", "1", "2", "3", "4", "5"};
	/** The default in {@link #wholeOptions()}: "3". */
	public static final int WHOLE_DEFAULT_INDEX = 3;

	private GuiScaleChoice() {
	}

	/** The key/label pairs for an {@link OptionSetting} ({@code "auto", "Auto", "1", "1", ...}), with the half steps. */
	public static String[] options() {
		String[] out = new String[KEYS.length * 2];
		for (int i = 0; i < KEYS.length; i++) {
			out[2 * i] = KEYS[i];
			out[2 * i + 1] = LABELS[i];
		}
		return out;
	}

	/**
	 * The key/label pairs for an {@link OptionSetting} with only Minecraft's own whole scales (no half steps), for a line that
	 * can't draw at a fraction (1.8.9).
	 */
	public static String[] wholeOptions() {
		String[] out = new String[WHOLE_KEYS.length * 2];
		for (int i = 0; i < WHOLE_KEYS.length; i++) {
			out[2 * i] = WHOLE_KEYS[i];
			out[2 * i + 1] = i == 0 ? "Auto" : WHOLE_KEYS[i];
		}
		return out;
	}

	public static int count() {
		return KEYS.length;
	}

	/** The scale choice {@code index} asks for (0 for Auto or an index out of range). */
	public static double requested(int index) {
		return index < 0 || index >= VALUES.length ? 0 : VALUES[index];
	}

	/**
	 * The largest scale (a whole GUI unit at least {@link #MIN_W} wide and {@link #MIN_H} tall) a {@code windowW × windowH}
	 * window can hold, as a real number: {@code min(windowW / 320, windowH / 240)}, at least 1 (even a window too small for 1
	 * uses 1, as Minecraft does).
	 */
	public static double fitLimit(int windowW, int windowH) {
		return Math.max(1.0, Math.min(windowW / (double) MIN_W, windowH / (double) MIN_H));
	}

	/**
	 * The scale to draw at for a request of {@code requested} (0: Auto) on a {@code windowW × windowH} window: the request when
	 * it fits, otherwise the largest step that fits; Auto is the largest step that fits. Always one of the steps (never below 1),
	 * so it never makes the GUI smaller than Minecraft's minimum and never overflows the window.
	 */
	public static double applied(double requested, int windowW, int windowH) {
		double limit = fitLimit(windowW, windowH);
		double cap = requested <= 0 ? limit : Math.min(requested, limit);
		for (double step : STEPS) {
			if (step <= cap + 1e-6) {
				return step;
			}
		}
		return 1.0;
	}

	/** {@link #applied} for the choice at {@code index}. */
	public static double appliedFor(int index, int windowW, int windowH) {
		return applied(requested(index), windowW, windowH);
	}

	/** Whether {@code scale} is a whole number of pixels per unit (Minecraft's own sizes; not a half step). */
	public static boolean whole(double scale) {
		return Math.abs(scale - Math.rint(scale)) < 1e-6;
	}
}

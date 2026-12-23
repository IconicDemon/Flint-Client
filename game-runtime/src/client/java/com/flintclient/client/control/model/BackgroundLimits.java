package com.flintclient.client.control.model;

/**
 * Performance › In the background: the slider steps of its rows ({@link VideoOptions#UNFOCUSED_FPS}, {@link VideoOptions#IDLE_AFTER},
 * {@link VideoOptions#IDLE_FPS}) and the values they stand for. Where the bundled Dynamic FPS mod runs, these rows are its
 * settings (a frame-rate target: -1 no limit, 0 nothing drawn; an idle timeout in seconds: 0 never), so one set of rows owns
 * the background; without it, Flint's own limiter (the Limit when unfocused / idle switches, Inactive FPS and the idle
 * minutes and seconds). Pure logic.
 */
public final class BackgroundLimits {
	/** An FPS slider's top step: no limit, the game's own frame rate. */
	public static final int SAME_AS_GAME = 61;
	/** Idle after, by slider step: Never, 30 s, then 1, 2, 3, 5, 10, 15, 30 and 60 minutes. */
	static final int[] IDLE_STEPS = {0, 30, 60, 120, 180, 300, 600, 900, 1800, 3600};
	/** The idle slider's step for 5 minutes (Dynamic FPS's default and Flint's). */
	public static final int IDLE_DEFAULT_STEP = 5;

	private BackgroundLimits() {
	}

	/** The idle slider's last step. */
	public static int idleSteps() {
		return IDLE_STEPS.length - 1;
	}

	/** The idle slider's label for {@code step}. */
	public static String idleLabel(int step) {
		int seconds = IDLE_STEPS[Math.max(0, Math.min(idleSteps(), step))];
		if (seconds == 0) {
			return "Never";
		}
		return seconds < 60 ? seconds + " s" : seconds / 60 + " min";
	}

	/** The idle time of slider step {@code step}, in seconds (0: never). */
	public static int idleSeconds(int step) {
		return IDLE_STEPS[Math.max(0, Math.min(idleSteps(), step))];
	}

	/** The slider step nearest {@code seconds} (0 or less: Never; a time between steps goes to the nearer one). */
	public static int idleStep(int seconds) {
		if (seconds <= 0) {
			return 0;
		}
		int best = 1;
		for (int i = 1; i < IDLE_STEPS.length; i++) {
			if (Math.abs(IDLE_STEPS[i] - seconds) < Math.abs(IDLE_STEPS[best] - seconds)) {
				best = i;
			}
		}
		return best;
	}

	/** An FPS slider's value for a frame-rate target (below 0: no limit). */
	public static int fpsStep(int target, int min) {
		if (target < 0 || target >= SAME_AS_GAME) {
			return SAME_AS_GAME;
		}
		return Math.max(min, target);
	}

	/** The frame-rate target of an FPS slider's value (-1: no limit). */
	public static int fpsTarget(int step) {
		return step >= SAME_AS_GAME ? -1 : Math.max(0, step);
	}
}

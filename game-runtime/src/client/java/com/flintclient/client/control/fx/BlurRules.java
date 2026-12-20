/*
 * Smooth is adapted from AFKZ Motion Blur 1.0 by Neerajisafk (MIT; META-INF/licenses/MIT-AFKZMotionBlur.txt): its temporal
 * blend of the last blended frame into the new one, its default look and its history resets. Natural is Natural Motion Blur
 * 1.4.5's velocity blur (LGPL-3.0; see NmbTiming).
 */
package com.flintclient.client.control.fx;

/**
 * Motion Blur's two modes and the rules every Minecraft line shares, free of Minecraft classes (unit tested).
 *
 * <ul>
 * <li><b>Smooth</b> (the default): the trail AFKZ Motion Blur and most PvP clients draw. Each frame keeps a share
 * of the last blended frame and adds the new one on top, in linear light. AFKZ keeps a fixed share per frame (its default
 * keeps 0.675), so its trail shortens as the frame rate rises; here the share follows the time the frame took
 * ({@link #smoothKept}): the trail fades with a time constant ({@link #trailSeconds}), at 50% AFKZ's default as it looks at
 * 144 FPS, so it looks the same at 60 and 240 FPS (at 240 FPS it is simply made of more frames, smoother still). The default
 * strength ({@link #DEFAULT_STRENGTH}) is lighter.</li>
 * <li><b>Natural</b>: Natural Motion Blur's velocity blur ({@link NmbTiming}), each pixel blurred along its own motion. It needs
 * Minecraft's depth buffer as the world drew it; a shader pack draws the world through its own buffers, so with one on, Natural
 * blurs as Smooth instead ({@link #effectiveMode}) rather than smearing blocks the depth buffer no longer describes.</li>
 * </ul>
 *
 * <p>The trail starts over ({@link Scene}) whenever the last frame isn't a frame of the same view: a new world or dimension, a
 * respawn, a resize or fullscreen switch, a screen opening or closing, pausing, the window losing or regaining focus, F1, F5, a
 * shader pack turned on or off, a stall or a teleport ({@link NmbTiming#continues}), as AFKZ resets its history.
 */
public final class BlurRules {
	/** The modes, in the order of the Mode setting ({@code VisualMods.MotionBlur.MODE}). */
	public static final int SMOOTH = 0;
	public static final int NATURAL = 1;

	/**
	 * The default strength (percent): a light trail, the one PvP clients ship by default. Their blend keeps about half of the
	 * last frame under each new one, measured frame by frame while turning (0.5 a frame, the trail settling in 3 to 4 frames);
	 * at 144 FPS, where most players play, that is a mean age of one frame (6.9 ms), and 35% here keeps 0.48 at 144 FPS (6.4 ms),
	 * the same at every frame rate. AFKZ Motion Blur's default look is 50% (twice as long); Natural is 0.7 (Natural Motion
	 * Blur's 1.00 is 50%). A strength a player saved stays as it is.
	 */
	public static final int DEFAULT_STRENGTH = 35;
	/** The most of the trail one frame keeps (at the strongest setting and a very high frame rate). */
	static final double MAX_KEPT = 0.995;
	/** Smooth's time constant at 100% (seconds): a long, heavy trail. */
	static final double MAX_TRAIL_SECONDS = 0.06;
	/** AFKZ Motion Blur's default (its strongest preset) keeps 0.675 of the trail per frame; at 144 FPS that fades this fast. */
	static final double AFKZ_DEFAULT_TRAIL_SECONDS = (1 / 144.0) / -Math.log(0.675);
	/** The strength curve's exponent: 50% is {@link #AFKZ_DEFAULT_TRAIL_SECONDS}, 100% {@link #MAX_TRAIL_SECONDS}. */
	private static final double CURVE = Math.log(MAX_TRAIL_SECONDS / AFKZ_DEFAULT_TRAIL_SECONDS) / Math.log(2);

	private BlurRules() {
	}

	/** {@code mode} as drawn: Natural blurs as Smooth while a shader pack draws the world. */
	public static int effectiveMode(int mode, boolean shaderPack) {
		return mode == NATURAL && !shaderPack ? NATURAL : SMOOTH;
	}

	/**
	 * Smooth's time constant at {@code percent} strength (seconds): the trail fades to a third of itself in this long. 0.06 × s^1.76,
	 * s the strength from 0 to 1: 50% is AFKZ Motion Blur's default as it looks at 144 FPS (17.7 ms), 100% 60 ms, 25% 5 ms.
	 */
	public static double trailSeconds(int percent) {
		double s = Math.max(0, Math.min(100, percent)) / 100.0;
		return MAX_TRAIL_SECONDS * Math.pow(s, CURVE);
	}

	/**
	 * The share of the trail Smooth keeps under a frame that took {@code seconds}: e^(−seconds / {@link #trailSeconds}), so the
	 * trail fades by time, not by frames. A slow frame (a hitch, at most a quarter second counts) shows mostly itself; an unknown
	 * frame time counts as a sixtieth.
	 */
	public static float smoothKept(int percent, float seconds) {
		double tau = trailSeconds(percent);
		if (!(tau > 0)) {
			return 0;
		}
		double t = seconds > 0 ? Math.min(seconds, NmbTiming.MAX_GAP_SECONDS) : 1 / 60.0;
		return (float) Math.min(MAX_KEPT, Math.exp(-t / tau));
	}

	/**
	 * {@link #smoothKept} for a frame drawn with the in-between fill ({@link #fillSpan}), so that Smooth's blur is as long at every
	 * frame rate as the trail alone was at 144 FPS (its tuned look; at 50%, AFKZ's default). How long a blur looks goes by the
	 * mean age of what it shows: the trail alone at 144 FPS shows frames h·k/(1 − k) old on average (h = 1/144 s, k its share
	 * kept), which is h / (e^(h/τ) − 1); the fill spreads each frame over its share of the frame time, half of that on average;
	 * the trail keeps whatever share makes up the rest, k = a / (a + t) for a mean age a and frames t apart. Same limits as
	 * {@link #smoothKept}.
	 */
	public static float smoothKeptFilled(int percent, float seconds) {
		double age = tunedAge(percent);
		if (!(age > 0)) {
			return 0;
		}
		double t = seconds > 0 ? Math.min(seconds, NmbTiming.MAX_GAP_SECONDS) : 1 / 60.0;
		double trail = age - fillSpan(percent, seconds) * t / 2;
		if (!(trail > 0)) {
			return 0;
		}
		return (float) Math.min(MAX_KEPT, trail / (trail + t));
	}

	/** The mean age of what the trail alone shows at 144 FPS (seconds): h·k/(1 − k) = h / (e^(h/τ) − 1), h = 1/144 s. */
	static double tunedAge(int percent) {
		double tau = trailSeconds(percent);
		if (!(tau > 0)) {
			return 0;
		}
		double h = 1 / 144.0;
		return h / Math.expm1(h / tau);
	}

	/**
	 * Smooth's in-between fill: the share of this frame's camera turn the new frame is spread across, behind where things are
	 * now (the accumulate shaders). A trail of whole frames shows separate copies once the view turns faster than the frame rate
	 * follows (a copy every 3° of a 180°-a-second turn at 60 FPS); spread over the turn its frame covered, each frame joins the
	 * last into one even trail. The whole frame while the blur's length allows ({@link #smoothKeptFilled} keeps it as long as the
	 * tuned look), less where the blur is shorter than half a frame (a low strength at a low frame rate: there the trail keeps
	 * nothing and the spread alone is the blur, as long as the tuned look). 0 for an unknown or stalled frame
	 * ({@link NmbTiming#MAX_GAP_SECONDS}) or Smooth off.
	 */
	public static float fillSpan(int percent, float seconds) {
		double age = tunedAge(percent);
		if (!(age > 0) || !(seconds > 0) || seconds > NmbTiming.MAX_GAP_SECONDS) {
			return 0;
		}
		return (float) Math.min(1, 2 * age / seconds);
	}

	/**
	 * Whether Smooth's trail starts over with this frame, which is then shown as it is: no trail yet, or a frame that keeps
	 * nothing of the trail and has no in-between fill either. Where the trail keeps nothing because the blur is shorter than
	 * half a frame ({@link #smoothKeptFilled} is 0: under about 78 FPS at 35%), the fill alone is the blur and is still drawn.
	 */
	public static boolean startsOver(boolean trailValid, float kept, boolean fill) {
		return !trailValid || !(kept > 0) && !fill;
	}

	/**
	 * The matrix Smooth's in-between fill reads each pixel's motion with, for the lines without double-precision matrices (1.8.9):
	 * from this frame's clip space to the last frame's, {@code prevProjection · prevView · T(camera move) · view⁻¹ · projection⁻¹},
	 * worked out in doubles (the camera's move is a hair's difference of two large numbers far away). All matrices are
	 * column-major, as OpenGL takes them; {@code (dx, dy, dz)} is the camera's position now minus then. False, and {@code out}
	 * untouched, if this frame's view or projection can't be inverted. Render thread only (shared scratch); allocation free.
	 */
	public static boolean reprojection(float[] out, float[] prevProjection, float[] prevView, double dx, double dy, double dz, float[] view,
		float[] projection) {
		if (!invert(view, REPRO_A) || !invert(projection, REPRO_B)) {
			return false;
		}
		multiply(REPRO_A, REPRO_B, REPRO_C);
		for (int c = 0; c < 4; c++) {
			// T(d) · m: each column's x, y and z gain d times its w.
			double w = REPRO_C[c * 4 + 3];
			REPRO_C[c * 4] += dx * w;
			REPRO_C[c * 4 + 1] += dy * w;
			REPRO_C[c * 4 + 2] += dz * w;
		}
		copy(prevView, REPRO_M);
		multiply(REPRO_M, REPRO_C, REPRO_A);
		copy(prevProjection, REPRO_M);
		multiply(REPRO_M, REPRO_A, REPRO_B);
		for (int i = 0; i < 16; i++) {
			out[i] = (float) REPRO_B[i];
		}
		return true;
	}

	private static final double[] REPRO_A = new double[16];
	private static final double[] REPRO_B = new double[16];
	private static final double[] REPRO_C = new double[16];
	private static final double[] REPRO_M = new double[16];

	private static void copy(float[] from, double[] to) {
		for (int i = 0; i < 16; i++) {
			to[i] = from[i];
		}
	}

	/** {@code out = a · b}, column-major; {@code out} is neither. */
	private static void multiply(double[] a, double[] b, double[] out) {
		for (int c = 0; c < 4; c++) {
			for (int r = 0; r < 4; r++) {
				out[c * 4 + r] = a[r] * b[c * 4] + a[4 + r] * b[c * 4 + 1] + a[8 + r] * b[c * 4 + 2] + a[12 + r] * b[c * 4 + 3];
			}
		}
	}

	/** {@code m}'s inverse into {@code inv} (by cofactors, in doubles); false if {@code m} is singular or not finite. */
	private static boolean invert(float[] f, double[] inv) {
		double[] m = REPRO_M;
		copy(f, m);
		inv[0] = m[5] * m[10] * m[15] - m[5] * m[11] * m[14] - m[9] * m[6] * m[15] + m[9] * m[7] * m[14] + m[13] * m[6] * m[11] - m[13] * m[7] * m[10];
		inv[4] = -m[4] * m[10] * m[15] + m[4] * m[11] * m[14] + m[8] * m[6] * m[15] - m[8] * m[7] * m[14] - m[12] * m[6] * m[11] + m[12] * m[7] * m[10];
		inv[8] = m[4] * m[9] * m[15] - m[4] * m[11] * m[13] - m[8] * m[5] * m[15] + m[8] * m[7] * m[13] + m[12] * m[5] * m[11] - m[12] * m[7] * m[9];
		inv[12] = -m[4] * m[9] * m[14] + m[4] * m[10] * m[13] + m[8] * m[5] * m[14] - m[8] * m[6] * m[13] - m[12] * m[5] * m[10] + m[12] * m[6] * m[9];
		inv[1] = -m[1] * m[10] * m[15] + m[1] * m[11] * m[14] + m[9] * m[2] * m[15] - m[9] * m[3] * m[14] - m[13] * m[2] * m[11] + m[13] * m[3] * m[10];
		inv[5] = m[0] * m[10] * m[15] - m[0] * m[11] * m[14] - m[8] * m[2] * m[15] + m[8] * m[3] * m[14] + m[12] * m[2] * m[11] - m[12] * m[3] * m[10];
		inv[9] = -m[0] * m[9] * m[15] + m[0] * m[11] * m[13] + m[8] * m[1] * m[15] - m[8] * m[3] * m[13] - m[12] * m[1] * m[11] + m[12] * m[3] * m[9];
		inv[13] = m[0] * m[9] * m[14] - m[0] * m[10] * m[13] - m[8] * m[1] * m[14] + m[8] * m[2] * m[13] + m[12] * m[1] * m[10] - m[12] * m[2] * m[9];
		inv[2] = m[1] * m[6] * m[15] - m[1] * m[7] * m[14] - m[5] * m[2] * m[15] + m[5] * m[3] * m[14] + m[13] * m[2] * m[7] - m[13] * m[3] * m[6];
		inv[6] = -m[0] * m[6] * m[15] + m[0] * m[7] * m[14] + m[4] * m[2] * m[15] - m[4] * m[3] * m[14] - m[12] * m[2] * m[7] + m[12] * m[3] * m[6];
		inv[10] = m[0] * m[5] * m[15] - m[0] * m[7] * m[13] - m[4] * m[1] * m[15] + m[4] * m[3] * m[13] + m[12] * m[1] * m[7] - m[12] * m[3] * m[5];
		inv[14] = -m[0] * m[5] * m[14] + m[0] * m[6] * m[13] + m[4] * m[1] * m[14] - m[4] * m[2] * m[13] - m[12] * m[1] * m[6] + m[12] * m[2] * m[5];
		inv[3] = -m[1] * m[6] * m[11] + m[1] * m[7] * m[10] + m[5] * m[2] * m[11] - m[5] * m[3] * m[10] - m[9] * m[2] * m[7] + m[9] * m[3] * m[6];
		inv[7] = m[0] * m[6] * m[11] - m[0] * m[7] * m[10] - m[4] * m[2] * m[11] + m[4] * m[3] * m[10] + m[8] * m[2] * m[7] - m[8] * m[3] * m[6];
		inv[11] = -m[0] * m[5] * m[11] + m[0] * m[7] * m[9] + m[4] * m[1] * m[11] - m[4] * m[3] * m[9] - m[8] * m[1] * m[7] + m[8] * m[3] * m[5];
		inv[15] = m[0] * m[5] * m[10] - m[0] * m[6] * m[9] - m[4] * m[1] * m[10] + m[4] * m[2] * m[9] + m[8] * m[1] * m[6] - m[8] * m[2] * m[5];
		double det = m[0] * inv[0] + m[1] * inv[4] + m[2] * inv[8] + m[3] * inv[12];
		if (det == 0 || !Double.isFinite(det)) {
			return false;
		}
		double scale = 1 / det;
		for (int i = 0; i < 16; i++) {
			inv[i] *= scale;
		}
		return true;
	}

	/** Natural's velocity strength at {@code percent}: Natural Motion Blur's 0–2, 50% its default 1.00. */
	public static float naturalStrength(int percent) {
		return Math.max(0, Math.min(100, percent)) / 50F;
	}

	/** The scene flags {@link Scene#same} compares: a screen open, paused, the window focused, the HUD hidden, a shader pack on. */
	public static int flags(boolean screen, boolean paused, boolean focused, boolean hudHidden, boolean shaderPack) {
		return (screen ? 1 : 0) | (paused ? 2 : 0) | (focused ? 4 : 0) | (hudHidden ? 8 : 0) | (shaderPack ? 16 : 0);
	}

	/**
	 * What the last frame showed: the world and player (by identity), the image size, the camera (first or third person), the
	 * mode and the {@link #flags}. A frame that differs in any of them starts the blur over. Render thread only; allocation free.
	 */
	public static final class Scene {
		private boolean ready;
		private int level;
		private int player;
		private int width;
		private int height;
		private int camera;
		private int mode;
		private int flags;

		/** Whether this frame shows the same scene as the last one; it becomes the last one either way. */
		public boolean same(int level, int player, int width, int height, int camera, int mode, int flags) {
			boolean same = ready && level == this.level && player == this.player && width == this.width && height == this.height
				&& camera == this.camera && mode == this.mode && flags == this.flags;
			ready = true;
			this.level = level;
			this.player = player;
			this.width = width;
			this.height = height;
			this.camera = camera;
			this.mode = mode;
			this.flags = flags;
			return same;
		}

		/** The next frame starts over. */
		public void reset() {
			ready = false;
		}
	}
}

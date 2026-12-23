package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.platform.Clock;
import com.flintclient.client.ui.Motion;
import com.flintclient.client.ui.kit.Kit;

/**
 * The 1.0.9 kit's motion (direction A): four durations, one calm ease-out for entrances, an ease-in for exits and one
 * ease-in-out for moves, opacity plus a small translate or scale, a
 * stagger of at most 20 ms over at most 6 items, and no loops (only {@link DsSkeleton} moves on its own). Under reduced motion
 * ("Menu animations" off, or Minecraft's signal) nothing moves: every change is a fade of at most 120 ms. Time is real frame time, so a transition
 * takes as long at 30 FPS as at 360. Platform-free. Render thread.
 */
public final class DsMotion {
	/** Hover and press colour changes. */
	public static final int FAST = 120;
	/** Switches, dropdowns, tab changes, small reveals. */
	public static final int BASE = 160;
	/** Dialogs, toasts, popovers settling. */
	public static final int SLOW = 220;
	/** Page and panel transitions (the longest anything takes). */
	public static final int PANEL = 280;
	/** A page leaving before the next one comes in (A: 110 ms ease-in). */
	public static final int EXIT = 110;
	/** A Flint menu closing: everything fades out together (A: 120 ms ease-in; the game gets input back at once). */
	public static final int CLOSE = 120;
	/** A dialog, sheet, popover or toast leaving (140 ms ease-in). */
	public static final int LEAVE = 140;
	/** A menu opening (A): the top bar fades in and drops 8 px over this long. */
	public static final int OPEN_BAR = 200;
	/** A menu opening (A): the content fades in and rises 8 px over this long, its first 6 steps {@link #STAGGER_MS} apart. */
	public static final int OPEN_CONTENT = 180;
	/** The rise of an entrance, in units (8 px). */
	public static final float RISE = 4;
	/** The scale an entrance starts from. */
	public static final float SCALE_FROM = 0.98F;
	/**
	 * Right Shift Home opening (audit D14): each card and everything on it (its icons, items, faces, the player) come in as one
	 * layer over this long, ease-out, rising {@link #RISE} (8 px), {@link #CARD_STAGGER} ms after the step before it.
	 */
	public static final int CARD_OPEN = 150;
	/**
	 * Between Home cards coming in; only the first {@link #CARD_STAGGER_MAX} steps wait (7 ms: the whole opening, 7 steps and the
	 * last card's fade, stays within 200 ms, owner 12-21).
	 */
	public static final int CARD_STAGGER = 7;
	public static final int CARD_STAGGER_MAX = 8;
	/**
	 * A page or category change (12-21 owner: instant but smooth): the new page is laid out and takes input on the press frame and
	 * fades in over this long on {@link #easeOutCubic}, sliding {@link #PAGE_SLIDE} units the way the tabs moved (or rising
	 * {@link #RISE}); the old one takes no input and fades out over {@link #PAGE_OUT}, overlapping (never a wait).
	 */
	public static final int PAGE_IN = 165;
	public static final int PAGE_OUT = 55;
	public static final float PAGE_SLIDE = 8;
	/**
	 * Where a page change starts on its press frame (review 12-22, round 2: the click shows on frame 0, and no frame ever draws
	 * two pages' text over each other): a fade-through. The old page is gone on the press frame ({@code 0}: never drawn again);
	 * the new one starts at {@link #PAGE_IN_FROM}, its slide already that far along, and is all there by {@link #PAGE_IN}.
	 */
	public static final float PAGE_OUT_FROM = 0.0F;
	/**
	 * Review 12-22, round 3: 0.62 (0.45 read as a dim blink on every tab hop): the new page is most of the way in on the press
	 * frame, so hopping tabs never dips the content; its 8-unit slide and the 165 ms ease-out cubic still carry it in.
	 */
	public static final float PAGE_IN_FROM = 0.62F;
	/**
	 * The tab bar's accent line and the settings nav's highlight gliding to the picked item: {@link #markMillis} by how far it
	 * travels (review 12-22, round 3: at 115 ms with a 35 ms lead it was two thirds there on the click frame and done by 40 ms,
	 * a teleport). {@code MARK} is the one-step glide.
	 */
	public static final int MARK = 120;
	/** A mark gliding 4 or more steps (tabs or nav rows) takes this long; one step {@link #MARK}, 20 ms more a step between. */
	public static final int MARK_MAX = 180;
	public static final int MARK_STEP = 20;
	/**
	 * How far (a share of its time) a mark's glide is already along on its press frame: about one frame, so the click shows on
	 * that very frame with the mark 20 % of the way (ease-out cubic of 0.072), and the rest of the way is seen travelling.
	 */
	public static final float MARK_LEAD_SHARE = 0.072F;
	/** A switch's knob sliding across. */
	public static final int KNOB = 120;
	/** How far (ms) a knob's slide is already along on its press frame: a third of the way, the track a third coloured. */
	public static final int KNOB_LEAD = 15;
	/** A Flint menu opening: where its content (and dim) starts on the first frame, its rise that far along. */
	public static final float OPEN_FROM = 0.33F;
	/** A Flint menu closing: the panels drop to this on the press frame, then fade out over {@link #CLOSE_FAST}. */
	public static final float CLOSE_FROM = 0.6F;
	public static final int CLOSE_FAST = 90;
	/** A hand-over between two of Flint's screens: the dim goes from the screen left's to this one's over this long. */
	public static final int DIM_HANDOVER = 160;
	/** Between items of one entrance (a page's blocks, tiles); the whole entrance stays within about 200 ms. */
	public static final int ITEM_STAGGER = 12;
	/** Between staggered items, and how many items stagger at most. */
	public static final int STAGGER_MS = 20;
	public static final int STAGGER_MAX = 6;

	private DsMotion() {
	}

	/** True when transitions are skipped. */
	public static boolean reduced() {
		return Kit.reduced();
	}

	/** Ease-out, direction A's cubic-bezier(0.16, 1, 0.3, 1): quick start, long calm settle. Entrances. */
	public static float easeOut(float t) {
		return bezier(clamp01(t), 0.16F, 1.0F, 0.3F, 1.0F);
	}

	/** Ease-in, cubic-bezier(0.4, 0, 1, 1): exits (a close, a page fading out, a toast leaving). */
	public static float easeIn(float t) {
		return bezier(clamp01(t), 0.4F, 0.0F, 1.0F, 1.0F);
	}

	/** Ease-in-out, cubic-bezier(0.65, 0, 0.35, 1): moves between two places (a tab mark, a switch knob). */
	public static float easeInOut(float t) {
		return bezier(clamp01(t), 0.65F, 0.0F, 0.35F, 1.0F);
	}

	/** CSS cubic-bezier({@code x1}, {@code y1}, {@code x2}, {@code y2}) at time {@code t}: Newton steps on x, then y. No allocation. */
	static float bezier(float t, float x1, float y1, float x2, float y2) {
		if (t <= 0) {
			return 0;
		}
		if (t >= 1) {
			return 1;
		}
		float u = t;
		for (int i = 0; i < 8; i++) {
			float x = curve(u, x1, x2) - t;
			if (Math.abs(x) < 1.0E-4F) {
				break;
			}
			float d = slope(u, x1, x2);
			if (Math.abs(d) < 1.0E-6F) {
				break;
			}
			u = clamp01(u - x / d);
		}
		// Newton can stall on flat starts; a few bisection steps finish it.
		float lo = 0;
		float hi = 1;
		for (int i = 0; i < 12 && Math.abs(curve(u, x1, x2) - t) >= 1.0E-4F; i++) {
			if (curve(u, x1, x2) < t) {
				lo = u;
			} else {
				hi = u;
			}
			u = (lo + hi) / 2;
		}
		return curve(u, y1, y2);
	}

	private static float curve(float u, float p1, float p2) {
		float v = 1 - u;
		return 3 * v * v * u * p1 + 3 * v * u * u * p2 + u * u * u;
	}

	private static float slope(float u, float p1, float p2) {
		float v = 1 - u;
		return 3 * v * v * p1 + 6 * v * u * (p2 - p1) + 3 * u * u * (1 - p2);
	}

	/** The extra delay of the {@code index}-th staggered item, in ms (only the first {@link #STAGGER_MAX} are staggered). */
	public static int stagger(int index) {
		return reduced() ? 0 : Math.min(Math.max(0, index), STAGGER_MAX - 1) * STAGGER_MS;
	}

	/**
	 * The linear opening progress (0..1) of the Home card at {@code step} (0 first) {@code sinceMs} after Home was shown: it
	 * waits {@link #CARD_STAGGER} ms a step, then takes {@link #CARD_OPEN} ms. 1 under reduced motion (no fade, no rise). Ease
	 * it with {@link #easeOut}; draw the card in {@code Canvas.pushLayer(eased)} so its content fades with it.
	 */
	public static float cardProgress(long sinceMs, int step) {
		if (reduced()) {
			return 1.0F;
		}
		int delay = Math.min(Math.max(0, step), CARD_STAGGER_MAX - 1) * CARD_STAGGER;
		return clamp01((sinceMs - delay) / (float) CARD_OPEN);
	}

	/** The translate of an entrance at {@code progress} (0..1, eased): {@link #RISE} units down to 0. */
	public static float rise(float progress) {
		return reduced() ? 0 : (1.0F - clamp01(progress)) * RISE;
	}

	/** The scale of an entrance at {@code progress}: {@link #SCALE_FROM} up to 1. */
	public static float scaleIn(float progress) {
		return reduced() ? 1.0F : SCALE_FROM + (1.0F - SCALE_FROM) * clamp01(progress);
	}

	/** Eases a hover or focus amount toward its target: in over about 90 ms, out over about 140 ms (colour changes only). */
	public static float hover(float current, boolean on) {
		float to = on ? 1.0F : 0.0F;
		return Kit.approach(current, to, Motion.tau(current, to, Motion.HOVER_IN, Motion.HOVER_OUT));
	}

	/** Ease-out cubic, 1 - (1 - t)^3: page changes, the tab and nav marks, switch knobs (soft, visible, no overshoot). */
	public static float easeOutCubic(float t) {
		float u = 1.0F - clamp01(t);
		return 1.0F - u * u * u;
	}

	/**
	 * Where an incoming page sits at {@code progress} (eased, 0..1) of {@link #PAGE_IN}, in units: {@code dir} -1/+1 slides it in
	 * from the left/right by {@link #PAGE_SLIDE} (the way the tabs moved), 0 rises it {@link #RISE}. {@code out[0]} x, {@code out[1]} y.
	 * Nothing moves under reduced motion.
	 */
	public static void pageShift(float progress, int dir, float[] out) {
		pageShift(progress, dir, reduced(), out);
	}

	/** {@link #pageShift(float, int, float[])} with the reduced-motion decision given (pure, for tests). */
	static void pageShift(float progress, int dir, boolean reduced, float[] out) {
		float left = reduced ? 0 : 1.0F - clamp01(progress);
		out[0] = dir == 0 ? 0 : Integer.signum(dir) * PAGE_SLIDE * left;
		out[1] = dir == 0 ? RISE * left : 0;
	}

	/** The incoming page's alpha {@code ms} after the press (pure: the curve {@link DsPages} draws, for tests). */
	static float pageInAlpha(float ms) {
		return PAGE_IN_FROM + (1 - PAGE_IN_FROM) * easeOutCubic(ms / PAGE_IN);
	}

	/** The outgoing page's alpha {@code ms} after the press (pure, as {@link #pageInAlpha}): 0, it is dropped on the press frame. */
	static float pageOutAlpha(float ms) {
		return PAGE_OUT_FROM * (1 - easeOutCubic(ms / PAGE_OUT));
	}

	/** Whether a page change keeps drawing the page left at all (false: a fade-through, the old page gone on the press frame). */
	public static boolean pageOutDrawn() {
		return PAGE_OUT_FROM > 0.001F;
	}

	/**
	 * How long a mark (the tab line, the nav highlight) glides over {@code steps} tabs or rows: {@link #MARK} for one, 20 ms more
	 * a step, {@link #MARK_MAX} from four on. Pure.
	 */
	public static int markMillis(float steps) {
		float n = Math.max(1.0F, Math.abs(steps));
		return Math.round(Math.min(MARK_MAX, MARK + (n - 1) * MARK_STEP));
	}

	/** The press-frame lead (ms) of a mark glide {@code millis} long ({@link #MARK_LEAD_SHARE}: the mark 20 % of the way). */
	public static int markLead(int millis) {
		return Math.max(1, Math.round(millis * MARK_LEAD_SHARE));
	}

	/**
	 * How far along (0..1 of the way) a mark gliding {@code millis} is {@code ms} after its press, its lead included (pure: the
	 * curve {@link DsTabs} and the settings nav draw, for tests).
	 */
	public static float markAt(float ms, int millis) {
		return easeOutCubic((ms + markLead(millis)) / millis);
	}

	static float clamp01(float t) {
		return t < 0 ? 0 : t > 1 ? 1 : t;
	}

	/**
	 * One animated value: moves from where it is to a target over a duration, eased. Make one per animated thing, once (no
	 * allocation per frame); read {@link #value()} while drawing.
	 */
	public static final class Tween {
		private float from;
		private float target;
		private float progress = 1.0F;
		private int millis = BASE;
		private int delay;
		/** 0 ease-out (entrances), 1 ease-in-out (moves), 2 ease-in (exits), 3 ease-out cubic (pages, marks, knobs). */
		private int curve;
		/** When the move last advanced (real time, so reading it twice in a frame doesn't speed it up). */
		private long lastNanos;

		public Tween(float start) {
			this.from = start;
			this.target = start;
		}

		/** Eases with {@link #easeInOut} instead of {@link #easeOut}. */
		public Tween inOut() {
			this.curve = 1;
			return this;
		}

		/** The next moves ease in ({@link #easeIn}): leaving (a close, a toast going). */
		public Tween exitCurve() {
			this.curve = 2;
			return this;
		}

		/** Eases with {@link #easeOutCubic}: page changes, the tab and nav marks, switch knobs. */
		public Tween cubic() {
			this.curve = 3;
			return this;
		}

		/** The next moves ease out ({@link #easeOut}): arriving (the default). */
		public Tween entryCurve() {
			this.curve = 0;
			return this;
		}

		/** Heads for {@code value} over {@code durationMillis}, from where it is now. */
		public Tween to(float value, int durationMillis) {
			return to(value, durationMillis, 0);
		}

		/** {@link #to(float, int)} after {@code delayMillis} (a stagger). */
		public Tween to(float value, int durationMillis, int delayMillis) {
			if (value == target && progress < 1.0F) {
				return this;
			}
			if (value == target && progress >= 1.0F && current() == value) {
				return this;
			}
			from = current();
			target = value;
			millis = Math.max(1, durationMillis);
			delay = Math.max(0, delayMillis);
			progress = 0;
			lastNanos = Clock.nanos();
			return this;
		}

		/**
		 * Puts the move just started {@code millis} along (no wait: a press frame already shows the move begun). Nothing under
		 * reduced motion, or with no move running.
		 */
		public Tween lead(int millis) {
			if (progress < 1.0F && delay == 0 && !reduced()) {
				progress = Math.min(1.0F, progress + millis / (float) this.millis);
			}
			return this;
		}

		/** Jumps to {@code value}. */
		public void snap(float value) {
			from = value;
			target = value;
			progress = 1.0F;
			delay = 0;
		}

		/** The value now (advanced by the real time since it was last read). */
		public float value() {
			if (progress < 1.0F) {
				// Reduced motion (direction A): no stagger, and every change takes at most FAST (a 120 ms fade; rise() and scaleIn()
				// stop moving anything).
				boolean calm = reduced();
				if (calm) {
					delay = 0;
				}
				{
					long now = Clock.nanos();
					float ms = Math.min(100.0F, (now - lastNanos) / 1.0E6F);
					lastNanos = now;
					if (delay > 0) {
						delay -= Math.round(ms);
						if (delay > 0) {
							return from;
						}
						ms = -delay;
						delay = 0;
					}
					progress = Math.min(1.0F, progress + ms / (calm ? Math.min(millis, FAST) : millis));
				}
			}
			return current();
		}

		private float current() {
			float e = curve == 1 ? easeInOut(progress) : curve == 2 ? easeIn(progress) : curve == 3 ? easeOutCubic(progress) : easeOut(progress);
			return from + (target - from) * e;
		}

		/** The linear progress of the current move (0..1). */
		public float raw() {
			return progress;
		}

		public float target() {
			return target;
		}

		/** Where the current move started. */
		public float from() {
			return from;
		}

		public boolean done() {
			return progress >= 1.0F;
		}
	}
}

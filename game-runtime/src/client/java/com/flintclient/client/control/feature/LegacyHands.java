package com.flintclient.client.control.feature;

import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.ToolMods.Animations;
import java.util.Arrays;

/**
 * Animations' 1.7 / 1.8 PvP, without Minecraft: how 1.7 and 1.8 placed a held item in first person, as a list of pose steps a
 * modern line applies just before the item is drawn, and the presets.
 *
 * <p>A modern line places a held item with its arm's pose (the swing's turn and the 45° it then takes back), then the item
 * model's first-person transform (vanilla's handheld and generated models: turned 0, -90, 25, moved 1.13, 3.2, 1.13 px, scaled
 * 0.68). 1.8 kept the 45° and drew the model at 0.4 with its own first-person transform (turned -135 about Y then 25 about Z,
 * moved 0, 4, 2 px, scaled 1.7) between a 2x and a 0.5x scale, which lands flat items exactly where modern holds them (1.8.9's
 * own game shows the same place) but rods 0.1 higher; 1.7 drew a flat item at 0.4, then 1.5, turned 50 about Y and 335 about Z, from a quad whose
 * front showed the texture mirrored. The steps here undo the modern 45° and model transform and apply the old ones, so
 * everything before them (swing, bob, re-equip, Item Customizer) stays as it is. The old blocking pose goes in after the 0.4
 * scale, as both versions did. Computed once; nothing is allocated per frame.
 */
public final class LegacyHands {
	/** Held item position: modern, 1.8, 1.7. */
	public static final int MODERN = 0;
	public static final int V1_8 = 1;
	public static final int V1_7 = 2;
	/** Kinds of held model: swords, tools and flat items (vanilla's handheld and generated share one transform); rods. */
	public static final int ITEM = 0;
	public static final int ROD = 1;
	/** Step codes: translate (x, y, z), turn about X, Y or Z (degrees), scale (all axes). */
	public static final int MOVE = 0;
	public static final int TURN_X = 1;
	public static final int TURN_Y = 2;
	public static final int TURN_Z = 3;
	public static final int SCALE = 4;
	/** Scale by (x, y, z). */
	public static final int SCALE_XYZ = 5;

	/** [position 1.8 or 1.7][kind][blocking] → steps (4 floats each: code, a, b, c). */
	private static final float[][][][] STEPS = new float[3][2][2][];

	static {
		for (int position = V1_8; position <= V1_7; position++) {
			for (int kind = ITEM; kind <= ROD; kind++) {
				for (int block = 0; block < 2; block++) {
					STEPS[position][kind][block] = build(position, kind, block == 1);
				}
			}
		}
	}

	private LegacyHands() {
	}

	/**
	 * The steps for a held item of {@code kind} at {@code position}, blocking or not; null when there is nothing to do (modern and
	 * not blocking). Blocking at the modern position uses 1.8's place, which the pose was made for.
	 */
	public static float[] steps(int position, int kind, boolean blocking) {
		if (!blocking && (position == MODERN || position == V1_8 && kind == ITEM)) {
			// 1.8 held flat items, swords and tools where modern does.
			return null;
		}
		return STEPS[position == MODERN ? V1_8 : position][kind][blocking ? 1 : 0];
	}

	private static float[] build(int position, int kind, boolean blocking) {
		Steps s = new Steps();
		// Back to the arm's pose before modern's last -45° about Y (1.7 and 1.8 kept it).
		s.turnY(45);
		s.scale(0.4F);
		if (blocking) {
			// Both versions' blocking pose, inside the 0.4 scale.
			s.move(-0.5F, 0.2F, 0);
			s.turnY(30);
			s.turnX(-80);
			s.turnY(60);
		}
		// 1.7 turned rods (and carrots on a stick) round before drawing them as any flat item; 1.8 used its own model transform.
		itemPart(s, position, kind);
		return s.done();
	}

	/**
	 * The steps for a bow being drawn ({@code pull}: ticks drawn, with the frame's part of a tick), written into {@code out};
	 * returns how many floats. Modern's draw pose (its turn, the shake, the pull's push and stretch, its last -45° and its model
	 * transform) is undone and 1.8's (its turn, -0.9 0.2 move, its shake, a push 2.5x as far) put in, drawn at 1.8's or 1.7's place.
	 */
	public static int bowSteps(int position, float pull, float[] out) {
		float power = pull / 20;
		power = Math.min(1, (power * power + power * 2) / 3);
		float shake = power > 0.1F ? (float) Math.sin((pull - 0.1F) * 1.3F) * (power - 0.1F) : 0;
		Steps s = new Steps(out);
		// Modern's draw pose, undone (its arm transform is 1.8's own, so it stays).
		s.turnY(45);
		s.scaleXyz(1, 1, 1 / (1 + power * 0.2F));
		s.move(0, -shake * 0.004F, -power * 0.04F);
		s.turnZ(9.785F);
		s.turnY(-35.3F);
		s.turnX(13.935F);
		s.move(0.2785682F, -0.18344387F, -0.15731531F);
		// 1.8's.
		s.turnY(45);
		s.scale(0.4F);
		s.turnZ(-18);
		s.turnY(-12);
		s.turnX(-8);
		s.move(-0.9F, 0.2F, 0);
		s.move(0, shake * 0.01F, power * 0.1F);
		s.scaleXyz(1, 1, 1 + power * 0.2F);
		itemPart(s, position, ITEM);
		return s.n;
	}

	/** The old model part (after the 0.4 scale and any pose) and the modern model transform undone. */
	private static void itemPart(Steps s, int position, int kind) {
		if (position == V1_7) {
			if (kind == ROD) {
				s.turnY(180);
			}
			s.move(0, -0.3F, 0);
			s.scale(1.5F);
			s.turnY(50);
			s.turnZ(335);
			s.move(-0.9375F, -0.0625F, 0);
			s.move(0.5F, 0.5F, -1 / 32F);
			s.turnY(180);
		} else {
			// 1.8 doubled a flat item before its model transform and halved it after: the move (0, 4, 2 px) counts twice.
			s.move(0, 8 / 16F, 4 / 16F);
			s.turnY(kind == ROD ? 45 : -135);
			s.turnZ(25);
			s.scale(1.7F);
		}
		s.scale(1 / 0.68F);
		s.turnZ(-25);
		if (kind == ROD) {
			s.turnY(-90);
			s.move(0, -1.6F / 16, -0.8F / 16);
		} else {
			s.turnY(90);
			s.move(-1.13F / 16, -3.2F / 16, -1.13F / 16);
		}
	}

	/** Applies steps; {@code mirrored} for the hand on the left of the screen (X moves and Y and Z turns change sign). */
	public interface Pose {
		void move(float x, float y, float z);

		void turn(int axis, float degrees);

		void scale(float s);

		/** Scale by (x, y, z): only the bow's draw stretches one axis. */
		void scale(float x, float y, float z);
	}

	/** Runs {@code steps} on {@code pose}. */
	public static void apply(float[] steps, boolean mirrored, Pose pose) {
		apply(steps, steps.length, mirrored, pose);
	}

	/** Runs the first {@code length} floats of {@code steps} on {@code pose}. */
	public static void apply(float[] steps, int length, boolean mirrored, Pose pose) {
		for (int i = 0; i < length; i += 4) {
			int code = (int) steps[i];
			float a = steps[i + 1];
			switch (code) {
				case MOVE -> pose.move(mirrored ? -a : a, steps[i + 2], steps[i + 3]);
				case TURN_X -> pose.turn(TURN_X, a);
				case TURN_Y, TURN_Z -> pose.turn(code, mirrored ? -a : a);
				case SCALE_XYZ -> pose.scale(a, steps[i + 2], steps[i + 3]);
				default -> pose.scale(a);
			}
		}
	}

	private static final class Steps {
		private float[] out;
		private int n;
		/** Whether {@link #out} may grow (not a caller's buffer). */
		private final boolean grows;

		Steps() {
			out = new float[64];
			grows = true;
		}

		Steps(float[] buffer) {
			out = buffer;
			grows = false;
		}

		private void add(int code, float a, float b, float c) {
			if (n + 4 > out.length) {
				if (!grows) {
					throw new IllegalStateException("step buffer too small");
				}
				out = Arrays.copyOf(out, out.length * 2);
			}
			out[n++] = code;
			out[n++] = a;
			out[n++] = b;
			out[n++] = c;
		}

		void move(float x, float y, float z) {
			add(MOVE, x, y, z);
		}

		void turnX(float d) {
			add(TURN_X, d, 0, 0);
		}

		void turnY(float d) {
			add(TURN_Y, d, 0, 0);
		}

		void turnZ(float d) {
			add(TURN_Z, d, 0, 0);
		}

		void scale(float s) {
			add(SCALE, s, 0, 0);
		}

		void scaleXyz(float x, float y, float z) {
			add(SCALE_XYZ, x, y, z);
		}

		float[] done() {
			return Arrays.copyOf(out, n);
		}
	}

	// ---------- presets ----------

	/**
	 * Animations' "Apply preset" row: a choice is applied to the 1.7 / 1.8 rows (and Armor hurt color), then the row goes back to
	 * "Choose…". True when something was applied.
	 */
	public static boolean applyPreset(ModuleState s) {
		int preset = s.option(Animations.LEGACY_PRESET);
		if (preset == 0) {
			return false;
		}
		// 1: Modern, 2: 1.8, 3: 1.7.
		int version = preset == 2 ? V1_8 : preset == 3 ? V1_7 : MODERN;
		s.set(Animations.HELD_POSITION, version);
		s.set(Animations.SWORD_BLOCKING, version);
		s.set(Animations.ARMOR_HURT, version != MODERN);
		s.set(Animations.SNEAK, version);
		s.set(Animations.OLD_REEQUIP, version != MODERN);
		s.set(Animations.THROWN_AT_ONCE, version != MODERN);
		s.set(Animations.LEGACY_PRESET, 0);
		return true;
	}

	/** 1.7's and 1.8's eye height while sneaking, as a share of the standing one (1.54 of 1.62). */
	public static final float SNEAK_EYE = 1.54F / 1.62F;

	/** The preset's name, for the notice. */
	public static String presetName(int preset) {
		return preset == 2 ? "1.8" : preset == 3 ? "1.7" : "Modern";
	}
}

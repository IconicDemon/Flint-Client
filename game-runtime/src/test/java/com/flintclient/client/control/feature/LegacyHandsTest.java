package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.ToolMods.Animations;
import org.junit.jupiter.api.Test;

/**
 * Animations' 1.7 / 1.8 PvP: the steps, put between a modern line's arm pose and its item transform, give exactly 1.8's and
 * 1.7's first-person chains; modern needs none; the presets set the rows.
 */
class LegacyHandsTest {
	private static final double EPS = 1e-5;

	/** A 4x4 matrix built from steps the way a pose stack would. */
	private static final class Matrix implements LegacyHands.Pose {
		double[][] m = identity();

		static double[][] identity() {
			return new double[][] {{1, 0, 0, 0}, {0, 1, 0, 0}, {0, 0, 1, 0}, {0, 0, 0, 1}};
		}

		void times(double[][] b) {
			double[][] r = new double[4][4];
			for (int i = 0; i < 4; i++) {
				for (int j = 0; j < 4; j++) {
					for (int k = 0; k < 4; k++) {
						r[i][j] += m[i][k] * b[k][j];
					}
				}
			}
			m = r;
		}

		@Override
		public void move(float x, float y, float z) {
			double[][] t = identity();
			t[0][3] = x;
			t[1][3] = y;
			t[2][3] = z;
			times(t);
		}

		@Override
		public void turn(int axis, float degrees) {
			double a = Math.toRadians(degrees);
			double c = Math.cos(a);
			double s = Math.sin(a);
			double[][] r = identity();
			if (axis == LegacyHands.TURN_X) {
				r[1][1] = c;
				r[1][2] = -s;
				r[2][1] = s;
				r[2][2] = c;
			} else if (axis == LegacyHands.TURN_Y) {
				r[0][0] = c;
				r[0][2] = s;
				r[2][0] = -s;
				r[2][2] = c;
			} else {
				r[0][0] = c;
				r[0][1] = -s;
				r[1][0] = s;
				r[1][1] = c;
			}
			times(r);
		}

		@Override
		public void scale(float s) {
			scale(s, s, s);
		}

		@Override
		public void scale(float x, float y, float z) {
			double[][] r = identity();
			r[0][0] = x;
			r[1][1] = y;
			r[2][2] = z;
			times(r);
		}
	}

	/** Modern's arm pose ends with -45° about Y; then the steps; then the modern model transform (handheld or rod). */
	private static double[][] modernWith(float[] steps, boolean rod) {
		Matrix m = new Matrix();
		m.turn(LegacyHands.TURN_Y, -45);
		if (steps != null) {
			LegacyHands.apply(steps, false, m);
		}
		if (rod) {
			m.move(0, 1.6F / 16, 0.8F / 16);
			m.turn(LegacyHands.TURN_Y, 90);
		} else {
			m.move(1.13F / 16, 3.2F / 16, 1.13F / 16);
			m.turn(LegacyHands.TURN_Y, -90);
		}
		m.turn(LegacyHands.TURN_Z, 25);
		m.scale(0.68F);
		return m.m;
	}

	private static double[][] v18(boolean rod, boolean blocking) {
		Matrix m = new Matrix();
		m.scale(0.4F);
		if (blocking) {
			m.move(-0.5F, 0.2F, 0);
			m.turn(LegacyHands.TURN_Y, 30);
			m.turn(LegacyHands.TURN_X, -80);
			m.turn(LegacyHands.TURN_Y, 60);
		}
		// 1.8.9's prepareInHand doubled a flat item, renderItem halved it after the transform: the move counts twice.
		m.scale(2);
		m.move(0, 4 / 16F, 2 / 16F);
		m.turn(LegacyHands.TURN_Y, rod ? 45 : -135);
		m.turn(LegacyHands.TURN_Z, 25);
		m.scale(1.7F);
		m.scale(0.5F);
		return m.m;
	}

	private static double[][] v17() {
		Matrix m = new Matrix();
		m.scale(0.4F);
		m.move(0, -0.3F, 0);
		m.scale(1.5F);
		m.turn(LegacyHands.TURN_Y, 50);
		m.turn(LegacyHands.TURN_Z, 335);
		m.move(-0.9375F, -0.0625F, 0);
		m.move(0.5F, 0.5F, -1 / 32F);
		m.turn(LegacyHands.TURN_Y, 180);
		return m.m;
	}

	private static void same(double[][] expected, double[][] actual) {
		same(expected, actual, EPS);
	}

	private static void same(double[][] expected, double[][] actual, double eps) {
		for (int i = 0; i < 4; i++) {
			for (int j = 0; j < 4; j++) {
				assertEquals(expected[i][j], actual[i][j], eps, "[" + i + "][" + j + "]");
			}
		}
	}

	@Test
	void modernNeedsNothing() {
		assertNull(LegacyHands.steps(LegacyHands.MODERN, LegacyHands.ITEM, false));
		assertNotNull(LegacyHands.steps(LegacyHands.MODERN, LegacyHands.ITEM, true));
	}

	@Test
	void stepsGiveTheOldChains() {
		assertNull(LegacyHands.steps(LegacyHands.V1_8, LegacyHands.ITEM, false));
		same(v18(true, false), modernWith(LegacyHands.steps(LegacyHands.V1_8, LegacyHands.ROD, false), true));
		same(v18(false, true), modernWith(LegacyHands.steps(LegacyHands.V1_8, LegacyHands.ITEM, true), false));
		same(v18(false, true), modernWith(LegacyHands.steps(LegacyHands.MODERN, LegacyHands.ITEM, true), false));
		same(v17(), modernWith(LegacyHands.steps(LegacyHands.V1_7, LegacyHands.ITEM, false), false));
	}

	@Test
	void modernHoldsFlatItemsAs18Did() {
		// 1.8.9's own first person (checked against its game's screenshots): flat items, swords and tools exactly where modern holds them.
		// Modern rounds its move to 1.13, 3.2, 1.13 px: within a thousandth of a block.
		same(v18(false, false), modernWith(null, false), 1e-3);
	}

	@Test
	void bowDrawnAs18() {
		for (float pull : new float[] {0, 3.5F, 15, 40}) {
			float power = pull / 20;
			power = Math.min(1, (power * power + power * 2) / 3);
			float shake = power > 0.1F ? (float) Math.sin((pull - 0.1F) * 1.3F) * (power - 0.1F) : 0;
			// Modern's draw pose (right hand), then the steps, then the bow's modern model transform.
			Matrix modern = new Matrix();
			modern.move(-0.2785682F, 0.18344387F, 0.15731531F);
			modern.turn(LegacyHands.TURN_X, -13.935F);
			modern.turn(LegacyHands.TURN_Y, 35.3F);
			modern.turn(LegacyHands.TURN_Z, -9.785F);
			modern.move(0, shake * 0.004F, 0);
			modern.move(0, 0, power * 0.04F);
			modern.scale(1, 1, 1 + power * 0.2F);
			modern.turn(LegacyHands.TURN_Y, -45);
			float[] out = new float[128];
			LegacyHands.apply(out, LegacyHands.bowSteps(LegacyHands.V1_8, pull, out), false, modern);
			modern.move(1.13F / 16, 3.2F / 16, 1.13F / 16);
			modern.turn(LegacyHands.TURN_Y, -90);
			modern.turn(LegacyHands.TURN_Z, 25);
			modern.scale(0.68F);
			// 1.8.9's: its first-person turn and scale, its bow pose, its model.
			Matrix old = new Matrix();
			old.turn(LegacyHands.TURN_Y, 45);
			old.scale(0.4F);
			old.turn(LegacyHands.TURN_Z, -18);
			old.turn(LegacyHands.TURN_Y, -12);
			old.turn(LegacyHands.TURN_X, -8);
			old.move(-0.9F, 0.2F, 0);
			old.move(0, shake * 0.01F, 0);
			old.move(0, 0, power * 0.1F);
			old.scale(1, 1, 1 + power * 0.2F);
			old.scale(2);
			old.move(0, 4 / 16F, 2 / 16F);
			old.turn(LegacyHands.TURN_Y, -135);
			old.turn(LegacyHands.TURN_Z, 25);
			old.scale(1.7F);
			old.scale(0.5F);
			same(old.m, modern.m);
		}
	}

	@Test
	void mirroredIsTheMirrorImage() {
		float[] steps = LegacyHands.steps(LegacyHands.V1_7, LegacyHands.ITEM, true);
		Matrix right = new Matrix();
		LegacyHands.apply(steps, false, right);
		Matrix left = new Matrix();
		LegacyHands.apply(steps, true, left);
		// left = M right M with M = scale(-1, 1, 1)
		for (int i = 0; i < 4; i++) {
			for (int j = 0; j < 4; j++) {
				double sign = (i == 0 ? -1 : 1) * (j == 0 ? -1 : 1);
				assertEquals(right.m[i][j] * sign, left.m[i][j], EPS);
			}
		}
	}

	@Test
	void presets() {
		ModuleState s = new ModuleState(Animations.DESCRIPTOR);
		assertFalse(s.bool(Animations.THROWN_AT_ONCE), "Minecraft's own look until asked");
		assertFalse(LegacyHands.applyPreset(s));
		s.set(Animations.LEGACY_PRESET, 3);
		assertTrue(LegacyHands.applyPreset(s));
		assertEquals(LegacyHands.V1_7, s.option(Animations.HELD_POSITION));
		assertEquals(2, s.option(Animations.SWORD_BLOCKING));
		assertTrue(s.bool(Animations.ARMOR_HURT));
		assertTrue(s.bool(Animations.THROWN_AT_ONCE), "1.7 drew thrown items at once");
		assertEquals(0, s.option(Animations.LEGACY_PRESET));
		s.set(Animations.LEGACY_PRESET, 2);
		LegacyHands.applyPreset(s);
		assertEquals(LegacyHands.V1_8, s.option(Animations.HELD_POSITION));
		assertEquals(1, s.option(Animations.SWORD_BLOCKING));
		s.set(Animations.LEGACY_PRESET, 1);
		LegacyHands.applyPreset(s);
		assertEquals(LegacyHands.MODERN, s.option(Animations.HELD_POSITION));
		assertEquals(0, s.option(Animations.SWORD_BLOCKING));
		assertFalse(s.bool(Animations.ARMOR_HURT));
		assertFalse(s.bool(Animations.THROWN_AT_ONCE));
	}
}

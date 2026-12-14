package com.flintclient.client.util;

/**
 * Clamping exactly as Minecraft's {@code Mth.clamp} did it until 26.4 removed it: it never throws (a float or double below the
 * minimum gives the minimum, anything else at most the maximum; an int or long is held between them), and NaN stays NaN.
 * Plain Java 17 (1.19.x's runtime has no {@code Math.clamp}) with no game classes, so every line compiles it unchanged.
 */
public final class FlintMath {
	private FlintMath() {
	}

	public static int clamp(int value, int min, int max) {
		return Math.min(Math.max(value, min), max);
	}

	public static long clamp(long value, long min, long max) {
		return Math.min(Math.max(value, min), max);
	}

	public static float clamp(float value, float min, float max) {
		return value < min ? min : Math.min(value, max);
	}

	public static double clamp(double value, double min, double max) {
		return value < min ? min : Math.min(value, max);
	}
}

package com.flintclient.client.control.feature;

/**
 * Particle Changer's amount per kind of particle, the part every line shares: how many particles to make for each one the game
 * makes, at a share in percent (0 none, 100 the one, 250 two or three). Pure.
 */
public final class ParticleAmounts {
	private ParticleAmounts() {
	}

	/** Particles to make for one, at {@code percent}, with {@code roll} a random number in [0, 1) for the fraction left over. */
	public static int copies(int percent, double roll) {
		if (percent <= 0) {
			return 0;
		}
		int whole = percent / 100;
		int rest = percent % 100;
		return whole + (rest > 0 && roll < rest / 100.0 ? 1 : 0);
	}

	/** The tint's RGB now: the colour, or with chroma on a hue that turns once every 4 seconds. */
	public static int tint(int rgb, boolean chroma, long nowMs) {
		if (!chroma) {
			return rgb & 0xFFFFFF;
		}
		return java.awt.Color.HSBtoRGB(nowMs % 4000 / 4000.0F, 0.8F, 1.0F) & 0xFFFFFF;
	}
}

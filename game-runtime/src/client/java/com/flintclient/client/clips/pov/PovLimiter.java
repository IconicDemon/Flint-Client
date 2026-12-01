package com.flintclient.client.clips.pov;

import java.util.ArrayDeque;

/**
 * The POV export mix's peak limiter, run over the whole mix before it is written: a look-ahead brickwall whose gain glides
 * down over {@link #LOOK_MS} before a loud hit and back up over {@link #RELEASE_MS} after, so no sample passes
 * {@link #CEILING} and, unlike clipping or a per-sample curve, it adds no harmonics. Those harmonics were what the AAC encoder
 * turned into overshoot (a mix shaped to -2 dBFS came out of the encoder at 0.0 dB).
 */
public final class PovLimiter {
	/** The mix's ceiling: -3 dBFS, under -1 dB after the AAC encoder's own overshoot at the export's bitrate. */
	public static final float CEILING = 0.708F;
	static final int LOOK_MS = 5;
	static final int RELEASE_MS = 80;

	private PovLimiter() {
	}

	/** Limits the first {@code n} samples of a stereo mix in place (the same gain on both channels: the image stays put). */
	public static void apply(float[] left, float[] right, int n, int rate) {
		if (n <= 0) {
			return;
		}
		int look = Math.max(1, rate * LOOK_MS / 1000);
		float[] need = new float[n];
		boolean any = false;
		for (int i = 0; i < n; i++) {
			float peak = Math.max(Math.abs(left[i]), Math.abs(right[i]));
			need[i] = peak > CEILING ? CEILING / peak : 1F;
			any |= need[i] < 1F;
		}
		if (!any) {
			return;
		}
		// m[i] = the smallest gain needed anywhere in [i, i + look] (a sliding minimum).
		float[] m = new float[n];
		ArrayDeque<Integer> q = new ArrayDeque<>();
		for (int i = n - 1; i >= 0; i--) {
			while (!q.isEmpty() && need[q.peekLast()] >= need[i]) {
				q.pollLast();
			}
			q.addLast(i);
			while (q.peekFirst() > i + look) {
				q.pollFirst();
			}
			m[i] = need[q.peekFirst()];
		}
		// Averaged over the look-ahead (a ramp, never above m where it matters), then released slowly.
		double sum = 0;
		float release = 1F / Math.max(1, rate * RELEASE_MS / 1000);
		float g = 1F;
		for (int i = 0; i < n; i++) {
			sum += m[i];
			if (i >= look) {
				sum -= m[i - look];
			}
			float avg = (float) (sum / Math.min(i + 1, look));
			float want = Math.min(avg, m[i]);
			g = Math.min(want, g + release);
			left[i] *= g;
			right[i] *= g;
		}
	}
}

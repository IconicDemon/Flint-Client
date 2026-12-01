package com.flintclient.client.clips.pov;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PovLimiterTest {
	@Test
	void loudHitsStayUnderTheCeilingAndQuietPassUntouched() {
		int rate = 48_000;
		int n = rate;
		float[] l = new float[n];
		float[] r = new float[n];
		for (int i = 0; i < n; i++) {
			double env = i > rate / 4 && i < rate / 2 ? 3.0 : 0.3;
			l[i] = (float) (env * Math.sin(i * 0.05));
			r[i] = (float) (env * 0.8 * Math.sin(i * 0.07));
		}
		float quiet = l[100];
		PovLimiter.apply(l, r, n, rate);
		for (int i = 0; i < n; i++) {
			assertTrue(Math.abs(l[i]) <= PovLimiter.CEILING + 1e-6F, "left " + i);
			assertTrue(Math.abs(r[i]) <= PovLimiter.CEILING + 1e-6F, "right " + i);
		}
		assertEquals(quiet, l[100], 1e-6F);
	}
}

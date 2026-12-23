package com.flintclient.client.backdrop.live;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.function.IntUnaryOperator;
import org.junit.jupiter.api.Test;

/** The cloud drift's step: the scene copied as it is, open sky the sky now, the scene's edges blended at the sky's share. */
class LiveDriftTest {
	private static final IntUnaryOperator SAME = c -> c;

	@Test
	void onlyTheSkyChanges() {
		int n = 4;
		int[] base = {0x101010, 0x202020, 0x303030, 0x404040};
		int[] laid = new int[n];
		for (int k = 0; k < n; k++) {
			laid[k] = base[k] | 0xFF000000;
		}
		// Pixel 0 open sky, 1 half sky, 2 and 3 scene.
		byte[] cover = {(byte) 255, (byte) 128, 0, 0};
		int[] skyAt = {0, 1};
		int[] sky0 = {0x505050, 0x505050, 0, 0};
		int[] now = {0x707070, 0x707070, 0x999999, 0x999999};
		int[] out = new int[n];
		LiveDrift.compose(laid, base, cover, skyAt, sky0, now, SAME, out);
		// Open sky: the sky now.
		assertEquals(0xFF707070, out[0]);
		// Half sky: the still with half the sky's change (+0x20 at 128/255: +16).
		assertEquals(0x20 + 16, out[1] & 255);
		// Scene: the still, whatever the sky holds there.
		assertEquals(0xFF303030, out[2]);
		assertEquals(0xFF404040, out[3]);
	}

	@Test
	void noSkyChangeKeepsTheEdgesAsTheStill() {
		int[] base = {0x123456};
		int[] laid = {0xFF123456};
		byte[] cover = {(byte) 100};
		int[] sky = {0x404040};
		int[] out = new int[1];
		LiveDrift.compose(laid, base, cover, new int[] {0}, sky, sky, SAME, out);
		assertEquals(0xFF123456, out[0]);
	}
}

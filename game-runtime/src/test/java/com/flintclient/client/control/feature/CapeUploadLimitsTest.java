package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.flintclient.client.control.store.CapeAnimation;
import com.flintclient.client.control.store.StoreEndpoint;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * An animated cape at the upload limits (the authoring guide's §2.4: scale 4 to 32, 2 to 120 frames, each 10 ms to 10 s, the
 * loop at most 60 s) is read as the Store serves it, and plays every frame for its own time; one step past a limit is refused
 * (the poster shows instead). The frame sizes and strips at every scale and count are CapeFramesTest's.
 */
class CapeUploadLimitsTest {
	private static CapeAnimation parse(int scale, int[] durations) {
		List<byte[]> strips = new ArrayList<>();
		int per = CapeAnimation.framesPerStrip(17 * scale);
		for (int first = 0; first < durations.length; first += per) {
			strips.add(new byte[] {(byte) first, (byte) (first >> 8)});
		}
		return CapeAnimation.parse(JsonParser.parseString(AnimatedCapeFixture.animationJson(scale, durations, strips, AnimatedCapeFixture.BUCKET)),
			StoreEndpoint.defaults());
	}

	private static int[] frames(int n, int millis) {
		int[] d = new int[n];
		Arrays.fill(d, millis);
		return d;
	}

	@Test
	void theExtremesTheUploadAllowsPlay() {
		// The shortest frames, the fewest frames, the largest scale.
		CapeAnimation fast = parse(32, frames(2, 10));
		assertNotNull(fast);
		assertEquals(20, fast.loopMillis());
		assertEquals(1, fast.frameAt(10), "the second frame after 10 ms");
		// The most frames at the smallest scale; 120 frames of 500 ms is the 60 s loop.
		CapeAnimation many = parse(4, frames(120, 500));
		assertNotNull(many);
		assertEquals(60_000, many.loopMillis());
		assertEquals(119, many.frameAt(59_999));
		assertEquals(0, many.frameAt(60_000), "and round again");
		// The longest frames: six of 10 s fill the 60 s loop.
		CapeAnimation slow = parse(16, frames(6, 10_000));
		assertNotNull(slow);
		assertEquals(5, slow.frameAt(59_000));
		// 120 HD frames: 40 strips of three.
		CapeAnimation hd = parse(32, frames(120, 100));
		assertNotNull(hd);
		assertEquals(40, hd.strips().size());
	}

	@Test
	void oneStepPastALimitIsRefused() {
		assertNull(parse(32, frames(1, 100)), "1 frame");
		assertNull(parse(16, frames(121, 100)), "121 frames");
		assertNull(parse(16, frames(4, 9)), "9 ms frames");
		assertNull(parse(16, frames(4, 10_001)), "a frame over 10 s");
		assertNull(parse(4, frames(120, 501)), "a loop over 60 s");
		assertNull(parse(2, frames(4, 100)), "scale 2");
		assertNull(parse(64, frames(4, 100)), "scale 64");
	}
}

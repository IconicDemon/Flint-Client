package com.flintclient.client.platform;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** A still cape prepared on the loader thread ({@link Texture#prepareMipmapped}) is exactly what the render thread made before. */
class TexturePreparedTest {
	@Test
	void preparedLevelsAreTheLayoutAndItsHalvings() {
		int w = 256;
		int h = 128;
		int[] argb = new Random(7).ints(w * h).toArray();
		int[] prepared = Texture.prepareMipmapped(argb, w, h);
		int[] layout = new int[w * h];
		for (int i = 0; i < layout.length; i++) {
			layout[i] = Texture.WRITE_LAYOUT.from(argb[i]);
		}
		// the top level is the layout change; the levels after it are withMips' halvings of it
		assertArrayEquals(layout, Arrays.copyOf(prepared, w * h));
		assertArrayEquals(Texture.withMips(layout, w, h), prepared);
	}

	@Test
	void aTextureWithoutLevelsIsLeftToThePlainUpload() {
		assertNull(Texture.prepareMipmapped(new int[64 * 32], 64, 32));
	}

	@Test
	void theLayoutTurnsBackIntoArgb() {
		Random random = new Random(11);
		for (int i = 0; i < 10_000; i++) {
			int argb = random.nextInt();
			assertEquals(argb, Texture.toArgb(Texture.WRITE_LAYOUT.from(argb)));
		}
	}
}

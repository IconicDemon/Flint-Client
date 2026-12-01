package com.flintclient.client.control.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.feature.CapePng;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

/**
 * The game's lossless WebP decoder against the files the Store's own encoder makes (Flint Admin src/lib/webp-lossless.ts,
 * through Backend scripts/release/webp-lossless.mjs) and libwebp's (through sharp): every file must give back exactly the
 * pixels it was made from, all four channels, the colour under transparent pixels too (the SHA-256 of their RGBA bytes,
 * resources webp/expected.txt). strip-88x2040.webp is the GOLDEN file both of their test suites pin (11,564 bytes,
 * da3e824f...).
 */
class WebpLosslessTest {
	@Test
	void everyFileDecodesToExactlyItsPixels() throws Exception {
		String expected = new String(read("expected.txt"), StandardCharsets.US_ASCII);
		int checked = 0;
		for (String line : expected.split("\n")) {
			if (line.isBlank()) {
				continue;
			}
			String[] f = line.trim().split(" ");
			String name = f[0];
			String sha = f[1];
			int rgbaBytes = Integer.parseInt(f[2]);
			String[] size = name.substring(name.lastIndexOf('-') + 1).split("x");
			int w = Integer.parseInt(size[0]);
			int h = Integer.parseInt(size[1]);
			assertEquals(w * h * 4, rgbaBytes, name);
			byte[] file = read(name + ".webp");
			assertTrue(WebpLossless.isWebp(file), name);
			CapePng.Image image = WebpLossless.decode(file, w, h);
			assertEquals(w, image.width(), name);
			assertEquals(h, image.height(), name);
			assertEquals(sha, sha256(rgba(image.argb())), name + ": pixels differ from the ones it was made from");
			checked++;
		}
		assertEquals(12, checked);
	}

	@Test
	void theGoldenFileIsTheOnePinnedByAdminAndBackend() throws Exception {
		byte[] golden = read("strip-88x2040.webp");
		assertEquals(11564, golden.length);
		assertEquals("da3e824f8e3cbc0d1090b25f79eaa03c193d7fb114612f8533a60c20e2a838c8", sha256(golden));
	}

	@Test
	void refusesTheWrongSizeAndBrokenFiles() throws Exception {
		byte[] file = read("noise-17x33.webp");
		assertThrows(CapePng.Refused.class, () -> WebpLossless.decode(file, 17, 34));
		assertThrows(CapePng.Refused.class, () -> WebpLossless.decode(Arrays.copyOf(file, file.length - 2), 17, 33));
		byte[] flipped = file.clone();
		flipped[flipped.length / 2] ^= 0x5a;
		// A flipped byte either fails a check or decodes to other pixels; never an exception other than Refused.
		try {
			CapePng.Image image = WebpLossless.decode(flipped, 17, 33);
			assertFalse(sha256(rgba(image.argb())).equals("7557bdc49366680337028d473ff11935547b9048cf0b7a3d449b955d0fd0ceb3"));
		} catch (CapePng.Refused expected) {
			// Fine.
		}
		assertThrows(CapePng.Refused.class, () -> WebpLossless.decode(new byte[] {'R', 'I', 'F', 'F'}, 1, 1));
		assertFalse(WebpLossless.isWebp(new byte[] {(byte) 0x89, 'P', 'N', 'G', 0, 0, 0, 0, 0, 0, 0, 0}));
	}

	private static byte[] rgba(int[] argb) {
		byte[] out = new byte[argb.length * 4];
		for (int i = 0, o = 0; i < argb.length; i++, o += 4) {
			int v = argb[i];
			out[o] = (byte) (v >>> 16);
			out[o + 1] = (byte) (v >>> 8);
			out[o + 2] = (byte) v;
			out[o + 3] = (byte) (v >>> 24);
		}
		return out;
	}

	private static String sha256(byte[] bytes) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
	}

	private static byte[] read(String name) throws IOException {
		try (InputStream in = WebpLosslessTest.class.getResourceAsStream("/webp/" + name)) {
			if (in == null) {
				throw new IOException("missing test resource webp/" + name);
			}
			return in.readAllBytes();
		}
	}
}

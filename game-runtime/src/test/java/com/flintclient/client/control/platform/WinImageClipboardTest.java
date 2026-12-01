package com.flintclient.client.control.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;

/** The bitmap Chat's message screenshot puts on the Windows clipboard: a 32-bit bottom-up DIB in BGRA. */
class WinImageClipboardTest {
	@Test
	void dibHeaderAndRowsAreBottomUpBgra() {
		BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
		image.setRGB(0, 0, 0xFF112233);
		image.setRGB(1, 1, 0xFFAABBCC);
		byte[] dib = WinImageClipboard.dib(image);
		assertEquals(40 + 2 * 2 * 4, dib.length);
		assertEquals(40, dib[0]);
		assertEquals(2, dib[4]);
		assertEquals(2, dib[8]);
		assertEquals(1, dib[12]);
		assertEquals(32, dib[14]);
		assertEquals(0, dib[16]);
		// The first row stored is the picture's last: its second pixel is 0xAABBCC, as B, G, R, A.
		assertEquals((byte) 0xCC, dib[40 + 4]);
		assertEquals((byte) 0xBB, dib[40 + 5]);
		assertEquals((byte) 0xAA, dib[40 + 6]);
		assertEquals((byte) 0xFF, dib[40 + 7]);
		// The picture's top-left pixel comes in the last row stored.
		assertEquals((byte) 0x33, dib[40 + 8]);
		assertEquals((byte) 0x11, dib[40 + 10]);
	}
}

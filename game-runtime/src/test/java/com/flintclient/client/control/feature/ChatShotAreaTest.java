package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/** Chat's message screenshot: the message's box in frame pixels, and the picture cut back to its text. */
class ChatShotAreaTest {
	private static final int BG = 0xFF000000;
	private static final int TEXT = 0xFFFFFFFF;

	@Test
	void guiBoxScalesToFramePixels() {
		// GUI scale 3: a 10 x 9 box at (2, 100) is 30 x 27 frame pixels at (6, 300).
		assertArrayEquals(new int[] {6, 300, 30, 27}, ChatShotArea.toFrame(2, 100, 12, 109, 3, 1920, 1080));
		// A fractional scale rounds outwards, so no edge pixel is lost.
		assertArrayEquals(new int[] {1, 1, 6, 5}, ChatShotArea.toFrame(1, 1, 4.1F, 3.5F, 1.5, 100, 100));
	}

	@Test
	void theBoxStaysInsideTheFrame() {
		assertArrayEquals(new int[] {0, 0, 50, 40}, ChatShotArea.toFrame(-5, -5, 80, 30, 2, 50, 40));
		assertNull(ChatShotArea.toFrame(60, 10, 90, 20, 1, 50, 40), "off to the right");
		assertNull(ChatShotArea.toFrame(10, 10, 10.5F, 20, 1, 50, 40), "too thin");
	}

	@Test
	void trimmedToJustPastTheText() {
		int w = 20;
		int h = 3;
		int[] px = fill(w, h, BG);
		px[1 * w + 7] = TEXT;
		assertEquals(8 + 4, ChatShotArea.trimmedWidth(px, w, h, 4, px[0]));
		// Never wider than the box.
		assertEquals(20, ChatShotArea.trimmedWidth(px, w, h, 40, px[0]));
		// Text reaching the right edge keeps it all.
		px[2 * w + 19] = TEXT;
		assertEquals(20, ChatShotArea.trimmedWidth(px, w, h, 4, px[0]));
	}

	@Test
	void backgroundOnlyAndNearColoursKeepTheBox() {
		int w = 10;
		int[] px = fill(w, 2, 0xFF102030);
		assertEquals(10, ChatShotArea.trimmedWidth(px, w, 2, 2, px[0]));
		// A step off (GPU rounding) is still background.
		px[5] = 0xFF112131;
		assertEquals(10, ChatShotArea.trimmedWidth(px, w, 2, 0, px[0]));
		px[5] = 0xFF405060;
		assertEquals(6, ChatShotArea.trimmedWidth(px, w, 2, 0, px[0]));
	}

	@Test
	void cropKeepsRowsAndMakesThemOpaque() {
		int w = 4;
		int[] px = {0x11000001, 0x11000002, 0x11000003, 0x11000004, 0x11000005, 0x11000006, 0x11000007, 0x11000008};
		assertArrayEquals(new int[] {0xFF000001, 0xFF000002, 0xFF000005, 0xFF000006}, ChatShotArea.cropColumns(px, w, 2, 2));
	}

	@Test
	void theLineAbovesUnderlineIsPaintedOver() {
		int w = 3;
		int[] px = fill(w, 3, BG);
		px[1] = 0xFF00FFFF;
		px[4] = TEXT;
		ChatShotArea.clearTop(px, w, 3, 1, 1, BG);
		assertEquals(BG, px[1]);
		assertEquals(TEXT, px[4], "the text below stays");
		ChatShotArea.clearTop(px, w, 3, 99, 0, BG);
		assertEquals(BG, px[8]);
	}

	@Test
	void theUnderlinesShadowGoesTooButNotTheLetters() {
		// 2 frame pixels per GUI pixel: an aqua underline in rows 0-1, its shadow one GUI pixel right and down in rows 2-3, and
		// a letter of this message (white) in row 2.
		int w = 8;
		int[] px = fill(w, 6, BG);
		int aqua = 0xFF55FFFF;
		for (int x = 0; x < 4; x++) {
			px[x] = aqua;
			px[w + x] = aqua;
			px[2 * w + x + 2] = 0xFF153F3F;
			px[3 * w + x + 2] = 0xFF153F3F;
		}
		px[2 * w + 7] = TEXT;
		ChatShotArea.clearTop(px, w, 6, 2, 0, BG);
		for (int i = 0; i < 4 * w; i++) {
			assertEquals(i == 2 * w + 7 ? TEXT : BG, px[i], "pixel " + i);
		}
	}

	@Test
	void theTagBarAtTheLeftIsntTakenForTheBackground() {
		// A grey tag bar in column 0, background from column 1, text in column 3.
		int w = 8;
		int[] px = fill(w, 2, BG);
		px[0] = 0xFFD0D0D0;
		px[w] = 0xFFD0D0D0;
		px[w + 3] = TEXT;
		int bg = ChatShotArea.background(px, w, 1, 0);
		assertEquals(BG, ChatShotArea.background(px, w, 1, 1));
		assertEquals(0xFFD0D0D0, ChatShotArea.background(px, w, 0, 5), "rows past the end read the last");
		assertEquals(BG, bg);
		assertEquals(4 + 2, ChatShotArea.trimmedWidth(px, w, 2, 2, bg));
		// Painting the top row over leaves the bar alone.
		px[5] = TEXT;
		ChatShotArea.clearTop(px, w, 2, 1, 1, bg);
		assertEquals(0xFFD0D0D0, px[0]);
		assertEquals(BG, px[5]);
	}

	private static int[] fill(int w, int h, int color) {
		int[] px = new int[w * h];
		java.util.Arrays.fill(px, color);
		return px;
	}
}

package com.flintclient.client.control.hud.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HudStackTest {
	private static final int START = HudStack.START;
	private static final int MIDDLE = HudStack.MIDDLE;
	private static final int END = HudStack.END;
	private static final float GAP = 1;

	/** A top-left mod at its default spot ({@code y} from the top), as the HUD adds it. */
	private static int topLeft(HudStack s, int module, float x, float y, float w, float h, float screenH) {
		return s.add(module, x, Math.min(y, screenH - h), w, h, 0, START, START, x, y);
	}

	private static float bottom(HudStack s, int k) {
		return s.top(k) + 12;
	}

	@Test
	void topLeftModsShareOneEdgeAndKeepTheGap() {
		HudStack s = new HudStack(8);
		int fps = topLeft(s, 0, 4, 4, 40, 12, 270);
		int playtime = topLeft(s, 1, 4, 4, 20, 9, 270);
		int potions = topLeft(s, 2, 5, 5, 30, 9, 270);
		s.solve(480, 270, GAP, 4);
		assertEquals(4, s.left(fps), 0.001F);
		assertEquals(4, s.left(playtime), 0.001F);
		assertEquals(4, s.left(potions), 0.001F, "a unit off the inset takes the one edge");
		assertEquals(4, s.top(fps), 0.001F);
		assertEquals(4 + 12 + GAP, s.top(playtime), 0.001F, "the gap is between real bounds");
		assertEquals(s.top(playtime) + 9 + GAP, s.top(potions), 0.001F);
	}

	@Test
	void theOrderIsTheSameAtEverySize() {
		// Weather (default 220) above Block Above (235), on a tall screen and on a short one where both are pushed.
		for (float screenH : new float[] {540, 256, 240}) {
			HudStack s = new HudStack(8);
			int custom = topLeft(s, 10, 4, 175, 60, 12, screenH);
			int chunks = topLeft(s, 11, 4, 190, 60, 12, screenH);
			int weather = topLeft(s, 12, 4, 220, 40, 12, screenH);
			int above = topLeft(s, 13, 4, 235, 50, 12, screenH);
			// Keystrokes, centred on the left side: after every top-left one.
			int keys = s.add(14, 4, screenH / 2 - 30, 60, 60, 0, START, MIDDLE, 4, 0);
			s.solve(480, screenH, GAP, 4);
			assertTrue(s.top(custom) < s.top(chunks), "custom text over chunks at " + screenH);
			assertTrue(s.top(chunks) < s.top(weather), "chunks over weather at " + screenH);
			assertTrue(s.top(weather) < s.top(above), "weather over block above at " + screenH);
			assertTrue(s.top(above) < s.top(keys), "block above over keystrokes at " + screenH);
			assertTrue(s.top(keys) + 60 <= screenH + 0.001F, "on screen at " + screenH);
			int[] column = {custom, chunks, weather, above};
			for (int i = 1; i < column.length; i++) {
				assertTrue(s.top(column[i]) >= bottom(s, column[i - 1]) + GAP - 0.001F, "no overlap at " + screenH);
			}
			assertTrue(s.top(keys) >= bottom(s, above) + GAP - 0.001F, "keystrokes clear at " + screenH);
		}
	}

	@Test
	void aColumnPastTheFootIsPulledUpInOrder() {
		HudStack s = new HudStack(4);
		int a = topLeft(s, 0, 4, 200, 40, 20, 240);
		int b = topLeft(s, 1, 4, 210, 40, 20, 240);
		int c = topLeft(s, 2, 4, 220, 40, 20, 240);
		s.solve(400, 240, GAP, 4);
		assertEquals(240 - 20, s.top(c), 0.001F, "the last sits on the foot");
		assertEquals(s.top(c) - GAP - 20, s.top(b), 0.001F);
		assertEquals(s.top(b) - GAP - 20, s.top(a), 0.001F);
	}

	@Test
	void bottomModsGoUpAndTopModsStayOverThem() {
		HudStack s = new HudStack(4);
		// Toggle Sneak's text at the bottom-left; a top-left mod whose default spot reaches it on a short screen.
		int sneak = s.add(0, 4, 240 - 4 - 10, 80, 10, 0, START, END, 4, 4);
		int head = topLeft(s, 1, 4, 250, 30, 30, 240);
		s.solve(400, 240, GAP, 4);
		assertEquals(240 - 4 - 10, s.top(sneak), 0.001F, "the bottom one keeps its spot");
		assertTrue(s.top(head) + 30 + GAP <= s.top(sneak) + 0.001F, "the top one sits over it");
	}

	@Test
	void whatAModDrawsPastItsBoxIsKeptClear() {
		// MEM at the top right, the minimap under it with compass letters 4 units past its frame.
		HudStack s = new HudStack(4);
		int mem = s.add(0, 480 - 4 - 50, 19, 50, 12, 0, END, START, 4, 19);
		int map = s.add(1, 480 - 4 - 80, 24, 80, 80, 4, END, START, 4, 24);
		s.solve(480, 270, GAP, 4);
		assertEquals(19 + 12 + GAP + 4, s.top(map), 0.001F, "the letters on the frame clear MEM by the gap");
		assertEquals(480 - 4 - 4 - 80, s.left(map), 0.001F, "the letters stay on screen");
		assertEquals(480 - 4 - 50, s.left(mem), 0.001F);
	}

	@Test
	void modsOnDifferentSidesNeverPushEachOther() {
		HudStack s = new HudStack(4);
		int left = topLeft(s, 0, 4, 4, 40, 12, 270);
		int right = s.add(1, 480 - 4 - 40, 4, 40, 12, 0, END, START, 4, 4);
		s.solve(480, 270, GAP, 4);
		assertEquals(4, s.top(left), 0.001F);
		assertEquals(4, s.top(right), 0.001F);
	}

	@Test
	void fullStackRefusesMore() {
		HudStack s = new HudStack(1);
		assertEquals(0, topLeft(s, 0, 4, 4, 10, 10, 100));
		assertEquals(-1, topLeft(s, 1, 4, 4, 10, 10, 100));
	}
}

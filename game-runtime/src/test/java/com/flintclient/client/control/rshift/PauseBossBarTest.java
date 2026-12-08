package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PauseBossBarTest {
	@Test
	void theTopBarMovesUnderBossBarsItWouldCover() {
		// The bars from 300 to 500 down to 40; the player chip and icons from 450 to 700 at the top.
		assertEquals(46, FlintPauseScreen.clearOf(10, 30, 450, 700, 300, 500, 40, 6));
	}

	@Test
	void theTopBarStaysWhenItIsClearOfTheBars() {
		assertEquals(10, FlintPauseScreen.clearOf(10, 30, 520, 700, 300, 500, 40, 6), "right of the bars");
		assertEquals(50, FlintPauseScreen.clearOf(50, 30, 450, 700, 300, 500, 40, 6), "already under them");
	}
}

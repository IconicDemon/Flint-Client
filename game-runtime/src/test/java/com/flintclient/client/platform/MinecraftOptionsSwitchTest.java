package com.flintclient.client.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * A menu switch over a Minecraft option that is still a choice on an older line (1.19.x's Smooth Lighting is Off / Minimum /
 * Maximum; 1.19.4 made it On / Off). Round 13's audit found the Graphics tab handing the choice's number to the switch, which
 * expects true / false (a ClassCastException the safety net caught, closing the menu on 1.19.2).
 */
class MinecraftOptionsSwitchTest {
	/** Stands in for 1.19.2's AmbientOcclusionStatus. */
	private enum Ao {
		OFF,
		MIN,
		MAX
	}

	@Test
	void theSwitchReadsOnForEveryChoiceButOff() {
		assertFalse(MinecraftOptions.switchOf(Ao.OFF));
		assertTrue(MinecraftOptions.switchOf(Ao.MIN));
		assertTrue(MinecraftOptions.switchOf(Ao.MAX));
	}

	@Test
	void theSwitchSetsOffOrTheFullChoice() {
		assertEquals(Ao.OFF, MinecraftOptions.choiceOf(Ao.values(), false));
		assertEquals(Ao.MAX, MinecraftOptions.choiceOf(Ao.values(), true));
	}

	@Test
	void aSwitchRoundTripsThroughTheChoice() {
		for (boolean on : new boolean[] {false, true}) {
			assertEquals(on, MinecraftOptions.switchOf((Ao) MinecraftOptions.choiceOf(Ao.values(), on)));
		}
	}
}

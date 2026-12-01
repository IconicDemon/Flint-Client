package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class FeaturesWorldTest {
	@AfterEach
	void leave() {
		Features.worldChanged(false);
	}

	@Test
	void aDimensionChangeKeepsTheTimeInTheWorldAndLeavingEndsIt() throws InterruptedException {
		Features.worldChanged(false);
		assertEquals(-1, Features.inWorldMs());
		Features.worldChanged(true);
		Thread.sleep(40);
		// Through a portal: a new world straight after the last one.
		Features.worldChanged(true);
		assertTrue(Features.inWorldMs() >= 40, "the play time goes on: " + Features.inWorldMs());
		Features.worldChanged(false);
		assertEquals(-1, Features.inWorldMs());
		Features.worldChanged(true);
		assertTrue(Features.inWorldMs() < 40, "a new join starts again: " + Features.inWorldMs());
	}

	@Test
	void toggleSprintStaysLatchedThroughAWorldChange() {
		Features.MOVEMENT.tick(true, false, true, false);
		Features.MOVEMENT.tick(false, false, true, false);
		assertTrue(Features.MOVEMENT.holdSprint());
		// A proxy moving you from the lobby to a duel: a new world.
		Features.worldChanged(false);
		Features.worldChanged(true);
		assertTrue(Features.MOVEMENT.holdSprint(), "still sprinting: only a tap lets go");
		Features.MOVEMENT.tick(true, false, true, false);
		assertTrue(!Features.MOVEMENT.holdSprint());
		Features.MOVEMENT.reset();
	}
}

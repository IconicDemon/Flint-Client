package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.PlayerMods;
import org.junit.jupiter.api.Test;

/** Toggle Sprint's Fly boost: faster flight while sprinting, the game's own speed back after, never a boosted one left behind. */
class FlyBoostTest {
	@Test
	void offUntilAskedAndNothingChangesWithoutIt() {
		ModuleState state = new ModuleState(PlayerMods.ToggleSprint.DESCRIPTOR);
		assertFalse(state.bool(PlayerMods.ToggleSprint.FLY_BOOST));
		assertEquals(4, state.decimal(PlayerMods.ToggleSprint.FLY_BOOST_AMOUNT), 1e-6);
		FlyBoost boost = new FlyBoost();
		assertTrue(Float.isNaN(boost.speed(0.05F, false, 4)));
	}

	@Test
	void boostsWhileAskedThenPutsTheGamesSpeedBack() {
		FlyBoost boost = new FlyBoost();
		assertEquals(0.2F, boost.speed(0.05F, true, 4), 1e-6);
		assertEquals(0.2F, boost.speed(0.2F, true, 4), 1e-6, "its own boosted speed isn't taken for the game's");
		assertTrue(boost.boosting());
		assertEquals(0.05F, boost.speed(0.2F, false, 4), 1e-6);
		assertFalse(boost.boosting());
		assertTrue(Float.isNaN(boost.speed(0.05F, false, 4)));
	}

	@Test
	void aNewSpeedFromTheGameIsTheNewBase() {
		FlyBoost boost = new FlyBoost();
		boost.speed(0.05F, true, 2);
		// The server sends new abilities mid-flight: the boost builds on its speed, and that is what comes back.
		assertEquals(0.16F, boost.speed(0.08F, true, 2), 1e-6);
		assertEquals(0.08F, boost.speed(0.08F * 2, false, 2), 1e-6);
		// Changed by the game while boosted, then stopped: the game's speed stays.
		boost.speed(0.05F, true, 2);
		assertEquals(0.07F, boost.speed(0.07F, false, 2), 1e-6);
	}
}

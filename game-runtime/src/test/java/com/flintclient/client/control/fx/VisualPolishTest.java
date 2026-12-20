package com.flintclient.client.control.fx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.mods.VisualMods;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class VisualPolishTest {
	@AfterEach
	void off() {
		VisualPolish.configure(false, false, 0, false);
	}

	@Test
	void sharpnessStepsAreTheOptionsInOrder() {
		assertEquals(2, VisualPolish.levelOf(0));
		assertEquals(4, VisualPolish.levelOf(1));
		assertEquals(8, VisualPolish.levelOf(2));
		assertEquals(16, VisualPolish.levelOf(3));
		assertEquals(16, VisualPolish.levelOf(9), "out of range: the nearest step");
		assertEquals(16, VisualPolish.levelOf(VisualMods.VisualPolish.SHARPNESS.defaultValue()), "16x to start");
	}

	@Test
	void theCardsLimitWins() {
		assertEquals(8, VisualPolish.clamp(8, 16));
		assertEquals(4, VisualPolish.clamp(8, 4));
		assertEquals(1, VisualPolish.clamp(8, 1), "no anisotropic filtering: none");
		assertEquals(1, VisualPolish.clamp(16, 0));
	}

	@Test
	void onlyTheModuleTurnsAnythingOn() {
		VisualPolish.configure(false, true, 2, true);
		assertEquals(1, VisualPolish.anisotropy());
		VisualPolish.configure(true, true, 3, true);
		assertEquals(16, VisualPolish.anisotropy());
		assertTrue(VisualPolish.pacing());
		VisualPolish.configure(true, false, 3, false);
		assertEquals(1, VisualPolish.anisotropy(), "sharp textures off: Minecraft's own filtering");
		assertFalse(VisualPolish.pacing());
	}

	@Test
	void evenFramePacingFollowsItsOwnSwitchWithTheModuleOff() {
		// A precise frame cap for everyone: the switch is on by default and Visual Polish is not.
		assertTrue(com.flintclient.client.control.model.mods.VisualMods.VisualPolish.PACING.defaultValue(), "on by default");
		VisualPolish.configure(false, true, 2, true);
		assertTrue(VisualPolish.pacing(), "Visual Polish off, Even frame pacing on (its default): paced");
		assertEquals(1, VisualPolish.anisotropy(), "the looks stay off with the module");
		VisualPolish.configure(false, true, 2, false);
		assertFalse(VisualPolish.pacing(), "switched off: Minecraft's own wait");
	}

	@Test
	void crisperDistanceIsANegativeMipBiasOnlyWhileOn() {
		VisualPolish.configure(true, true, 3, false, true);
		assertEquals(VisualPolish.CRISP_BIAS, VisualPolish.lodBias());
		assertTrue(VisualPolish.lodBias() < 0);
		VisualPolish.configure(true, true, 3, false, false);
		assertEquals(0, VisualPolish.lodBias());
		VisualPolish.configure(false, true, 3, false, true);
		assertEquals(0, VisualPolish.lodBias(), "mod off: Minecraft's own");
		VisualPolish.configure(false, false, 0, false);
	}
}

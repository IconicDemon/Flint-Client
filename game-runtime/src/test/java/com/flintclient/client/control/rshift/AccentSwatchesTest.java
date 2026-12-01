package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.ModuleRegistry;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.MusicMods.MusicPlayer;
import org.junit.jupiter.api.Test;

/** Music Player's accent discs: which one is chosen, and what a pick writes (a swatch is a Custom accent of its colour). */
class AccentSwatchesTest {
	@Test
	void discsFollowTheAccentAndItsColour() {
		ModuleState m = new ModuleState(ModuleRegistry.get(MusicPlayer.ID));
		assertEquals(0, AccentSwatches.chosen(m), "HUD style by default");
		assertTrue(AccentSwatches.pick(m, 1));
		assertEquals(MusicPlayer.ACCENT_ART, m.option(MusicPlayer.ACCENT));
		assertEquals(1, AccentSwatches.chosen(m));
		assertTrue(AccentSwatches.pick(m, 4));
		assertEquals(MusicPlayer.ACCENT_CUSTOM, m.option(MusicPlayer.ACCENT));
		assertEquals(MusicPlayer.ACCENT_SWATCHES[2], m.rgb(MusicPlayer.PROGRESS_COLOR));
		assertEquals(4, AccentSwatches.chosen(m));
		assertFalse(AccentSwatches.pick(m, 4), "the same pick changes nothing");
		m.set(MusicPlayer.PROGRESS_COLOR, 0x123456);
		assertEquals(-1, AccentSwatches.chosen(m), "a colour from the picker rings no swatch");
		assertTrue(AccentSwatches.pick(m, 0));
		assertEquals(0x123456, m.rgb(MusicPlayer.PROGRESS_COLOR), "back to the style keeps the custom colour for later");
	}
}

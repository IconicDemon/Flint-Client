package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.ModuleRegistry;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.VisualMods.Overlay;
import com.flintclient.client.control.model.mods.VisualMods.ViewModel;
import org.junit.jupiter.api.Test;

/** The View Model page's newer rows: the fire's height, opacity and hiding, Night Vision, the shield's height, Riptide, map in boat. */
class ViewOverlaysTest {
	private static ModuleState overlay() {
		return new ModuleState(ModuleRegistry.get(Overlay.ID));
	}

	private static ModuleState viewModel() {
		return new ModuleState(ModuleRegistry.get(ViewModel.ID));
	}

	@Test
	void theFireStartsLowAndFullyOpaque() {
		ModuleState o = overlay();
		assertEquals(-0.3F, ViewOverlays.fireHeight(o), 1e-6, "Overlay's fire starts as low as the old Low");
		assertEquals(100, o.integer(Overlay.FIRE_OPACITY));
		assertFalse(ViewOverlays.fireHidden(o, false));
		assertFalse(ViewOverlays.fireHidden(o, true), "Fire Resistance hides nothing until asked");
		o.set(Overlay.FIRE_HEIGHT, -0.6F);
		assertEquals(-0.6F, ViewOverlays.fireHeight(o), 1e-6);
	}

	@Test
	void zeroOpacityOrFireResistanceHidesTheFire() {
		ModuleState o = overlay();
		o.set(Overlay.FIRE_OPACITY, 0);
		assertTrue(ViewOverlays.fireHidden(o, false));
		o.set(Overlay.FIRE_OPACITY, 40);
		o.set(Overlay.FIRE_RESISTANCE, true);
		assertTrue(ViewOverlays.hidesWithFireResistance(o));
		assertTrue(ViewOverlays.fireHidden(o, true));
		assertFalse(ViewOverlays.fireHidden(o, false), "without the effect the flames stay");
	}

	@Test
	void opacityScalesOnlyTheAlpha() {
		assertEquals(0.9F, ViewOverlays.fireAlpha(0.9F, 100), 1e-6);
		assertEquals(0.45F, ViewOverlays.fireAlpha(0.9F, 50), 1e-6);
		assertEquals(0F, ViewOverlays.fireAlpha(0.9F, 0), 1e-6);
		assertEquals(0.9F, ViewOverlays.fireAlpha(0.9F, 250), 1e-6, "clamped to 100%");
		int vanilla = 0xE5FFFFFF; // Minecraft's flames: white at 90% alpha
		assertEquals(vanilla, ViewOverlays.fireColor(vanilla, 100));
		assertEquals(0x73FFFFFF, ViewOverlays.fireColor(vanilla, 50));
		assertEquals(0x00FFFFFF, ViewOverlays.fireColor(vanilla, 0));
		assertEquals(0x80123456, ViewOverlays.fireColor(0xFF123456, 50), "the colour itself is kept");
	}

	@Test
	void nightVisionNormalSteadyOrOff() {
		assertEquals(0.7F, ViewOverlays.nightVision(ViewOverlays.NIGHT_VISION_NORMAL, 0.7F), 1e-6);
		assertEquals(1F, ViewOverlays.nightVision(ViewOverlays.NIGHT_VISION_STEADY, 0.4F), 1e-6, "no flicker in its last seconds");
		assertEquals(0F, ViewOverlays.nightVision(ViewOverlays.NIGHT_VISION_OFF, 1F), 1e-6);
		assertEquals(ViewOverlays.NIGHT_VISION_NORMAL, overlay().option(Overlay.NIGHT_VISION), "Minecraft's by default");
	}

	@Test
	void theShieldMovesIdleAndBlockingApart() {
		ModuleState v = viewModel();
		assertEquals(0F, ViewOverlays.shieldHeight(v, false), 1e-6, "Minecraft's place by default");
		assertEquals(0F, ViewOverlays.shieldHeight(v, true), 1e-6);
		v.set(ViewModel.SHIELD_HEIGHT, -0.3F);
		v.set(ViewModel.SHIELD_BLOCKING_HEIGHT, -0.15F);
		assertEquals(-0.3F, ViewOverlays.shieldHeight(v, false), 1e-6);
		assertEquals(-0.15F, ViewOverlays.shieldHeight(v, true), 1e-6);
		v.set(ViewModel.SHIELD, false);
		assertEquals(0F, ViewOverlays.shieldHeight(v, false), 1e-6, "the Shield section off moves nothing");
		assertEquals(0F, ViewOverlays.shieldHeight(v, true), 1e-6);
	}

	@Test
	void riptideFixAndMapInBoatAreOffUntilAsked() {
		ModuleState v = viewModel();
		assertFalse(ViewOverlays.riptideFix(v));
		assertFalse(ViewOverlays.mapInBoat(v));
		v.set(ViewModel.RIPTIDE_SHIELD, true);
		v.set(ViewModel.MAP_IN_BOAT, true);
		assertTrue(ViewOverlays.riptideFix(v));
		assertTrue(ViewOverlays.mapInBoat(v));
		v.set(ViewModel.SHIELD, false);
		v.set(ViewModel.FIRST_PERSON, false);
		assertFalse(ViewOverlays.riptideFix(v), "with the Shield section");
		assertFalse(ViewOverlays.mapInBoat(v), "with First Person Items");
	}
}

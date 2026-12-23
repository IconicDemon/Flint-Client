package com.flintclient.client.control.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.mods.VisualMods.Overlay;
import com.flintclient.client.control.store.LayoutCodec;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

/** Overlay's old fire choice (Normal, Low, Hidden) became Fire height and Fire opacity (Flint 1.0.9): the flames look the same. */
class OverlayFireMigrationTest {
	private static JsonObject root(String fire) {
		return JsonParser.parseString("{\"schema\":1,\"name\":\"Test\",\"modules\":{\"overlay\":{\"enabled\":true,\"settings\":{\"fire\":\""
			+ fire + "\",\"pumpkin\":true}}}}").getAsJsonObject();
	}

	private static ModuleState overlay(String fire) {
		return LayoutCodec.read(root(fire), "test").module(Overlay.ID);
	}

	@Test
	void normalKeepsMinecraftsHeight() {
		ModuleState o = overlay("normal");
		assertEquals(0F, o.decimal(Overlay.FIRE_HEIGHT), 1e-6);
		assertEquals(100, o.integer(Overlay.FIRE_OPACITY));
		assertTrue(o.bool(Overlay.PUMPKIN), "the other rows are kept");
	}

	@Test
	void lowKeepsTheLowHeight() {
		ModuleState o = overlay("low");
		assertEquals(-0.3F, o.decimal(Overlay.FIRE_HEIGHT), 1e-6);
		assertEquals(100, o.integer(Overlay.FIRE_OPACITY));
	}

	@Test
	void hiddenBecomesZeroOpacity() {
		ModuleState o = overlay("hidden");
		assertEquals(0, o.integer(Overlay.FIRE_OPACITY));
	}

	@Test
	void theOldChoiceLeavesTheFileAndRunsOnce() {
		JsonObject root = root("normal");
		Layout layout = LayoutCodec.read(root, "test");
		LayoutCodec.write(layout, root);
		JsonObject settings = root.getAsJsonObject("modules").getAsJsonObject("overlay").getAsJsonObject("settings");
		assertFalse(settings.has("fire"));
		assertTrue(settings.has("fireHeight"));
		assertTrue(ModuleMigrations.retiredKeys(ModuleRegistry.get(Overlay.ID)).contains("fire"));
		assertEquals(0F, LayoutCodec.read(root, "test").module(Overlay.ID).decimal(Overlay.FIRE_HEIGHT), 1e-6);
	}
}

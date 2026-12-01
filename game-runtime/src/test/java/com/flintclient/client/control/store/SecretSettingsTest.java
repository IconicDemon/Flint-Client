package com.flintclient.client.control.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.Layout;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.MoreMods;
import com.google.gson.JsonPrimitive;
import org.junit.jupiter.api.Test;

/** A secret text (the Hypixel API key) is saved on this computer but never leaves it in a shared or exported profile. */
class SecretSettingsTest {
	private static final String KEY = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0";

	@Test
	void theKeyIsSavedButNeverShared() {
		Layout layout = new Layout("x", "X");
		ModuleState hypixel = layout.module(MoreMods.Hypixel.ID);
		assertTrue(hypixel.setFromJson(MoreMods.Hypixel.API_KEY, new JsonPrimitive(KEY)));
		assertTrue(MoreMods.Hypixel.API_KEY.isSecret());
		assertTrue(LayoutCodec.toJson(layout).toString().contains(KEY), "the saved file keeps it");
		assertEquals(KEY, LayoutCodec.read(LayoutCodec.toJson(layout), "x").module(MoreMods.Hypixel.ID).text(MoreMods.Hypixel.API_KEY));
		assertFalse(LayoutCodec.withoutSecrets(LayoutCodec.toJson(layout)).toString().contains(KEY));
		assertFalse(ShareCodes.payloadJson(layout).contains(KEY), "a share code leaves it out");
	}
}

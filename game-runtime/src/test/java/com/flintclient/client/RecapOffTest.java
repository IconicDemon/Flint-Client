package com.flintclient.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import com.flintclient.client.control.model.Layout;
import com.flintclient.client.control.model.ModuleRegistry;
import com.flintclient.client.control.store.LayoutCodec;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A release built without Recap ({@link FlintFeatures#RECAP} off, 1.0.5): no module, none of its hooks merged, and a layout
 * saved by a Flint that had Recap on reads and saves without it, its Recap settings left in the file for the release that has it.
 */
class RecapOffTest {
	@Test
	void noRecapModule() {
		assumeFalse(FlintFeatures.RECAP);
		assertNull(ModuleRegistry.find("flint_clips"), "no Recap card, settings or Save clip key");
	}

	@Test
	void noneOfRecapsHooksAreMerged() throws Exception {
		assumeFalse(FlintFeatures.RECAP);
		// this line's own mixins: every Recap capture and POV hook is one the plugin leaves out, and nothing else is
		List<String> recap = new ArrayList<>();
		List<String> others = new ArrayList<>();
		for (String config : List.of("/flintclient.version.mixins.json", "/flintclient.client.mixins.json")) {
			try (InputStream in = RecapOffTest.class.getResourceAsStream(config)) {
				if (in == null) {
					continue;
				}
				JsonObject json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
				String pkg = json.get("package").getAsString();
				for (String side : List.of("mixins", "client")) {
					if (json.has(side)) {
						json.getAsJsonArray(side).forEach(e -> {
							String name = pkg + "." + e.getAsString();
							(FlintFeatures.recapMixin(name) ? recap : others).add(e.getAsString());
						});
					}
				}
			}
		}
		for (String name : recap) {
			assertTrue(name.startsWith("clips.") || name.startsWith("pov."), name);
		}
		for (String name : others) {
			assertFalse(name.startsWith("clips.") || name.startsWith("pov."), name + " is Recap's but would be merged");
		}
		assertFalse(new FlintMixinPlugin().shouldApplyMixin("net.minecraft.client.Minecraft", "com.flintclient.client.mixin.pov.PovMinecraftMixin"));
		assertFalse(new FlintMixinPlugin().shouldApplyMixin("x", "com.flintclient.client.mixin.clips.RecapPresentMixin"));
	}

	@Test
	void aLayoutSavedWithRecapOnReadsAndKeepsItsRecapSettings() {
		assumeFalse(FlintFeatures.RECAP);
		JsonObject saved = LayoutCodec.toJson(new Layout("default", "Default"));
		JsonObject clips = JsonParser.parseString("{\"enabled\":true,\"settings\":{\"saveClipKey\":\"key.keyboard.f8\",\"clipSeconds\":60}}").getAsJsonObject();
		saved.getAsJsonObject("modules").add("flint_clips", clips.deepCopy());
		Layout read = LayoutCodec.read(saved, "default");
		assertEquals(LayoutCodec.read(LayoutCodec.toJson(new Layout("default", "Default")), "default"), read, "Recap's entry changes nothing here");
		LayoutCodec.write(read, saved);
		assertEquals(clips, saved.getAsJsonObject("modules").getAsJsonObject("flint_clips"), "left in the file as it was, for a release with Recap");
	}
}

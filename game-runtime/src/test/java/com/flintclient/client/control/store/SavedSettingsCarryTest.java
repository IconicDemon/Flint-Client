package com.flintclient.client.control.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.hud.HudPlacement;
import com.flintclient.client.control.model.Layout;
import com.flintclient.client.control.model.ModuleRegistry;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.VisualMods.Overlay;
import com.flintclient.client.control.rshift.Catalog;
import com.flintclient.client.control.rshift.CatalogKeys;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.zip.Deflater;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 1.0.9's grid keeps everyone's saved settings (mod-consolidation.md section 5): favourites saved under a module that is now a
 * group member move to its group card once; Overlay's old fire choice becomes the new sliders (also from an old share code);
 * an old profile's module ids, switches, settings and HUD places load unchanged.
 */
class SavedSettingsCarryTest {
	@TempDir
	Path config;

	private Path file() {
		return config.resolve("flintclient").resolve("control-center.json");
	}

	private void write(String json) throws IOException {
		Files.createDirectories(file().getParent());
		Files.writeString(file(), json, StandardCharsets.UTF_8);
	}

	private ControlSettings settings() {
		return new ControlSettings(config, JsonStoreTest.CLOCK);
	}

	@Test
	void oldFavouritesMoveToTheirGroupCardsOnce() throws IOException {
		// A 1.0.8 file: FPS, Zoom, Ping (both now in Stats), Armor Bar (Armor), Discord (now a General row) and a newer Flint's mod.
		write("""
			{"schema": 1, "library": {"favorites": ["fps", "zoom", "ping", "armor_bar", "discord", "from_a_newer_flint"]}}
			""");
		ControlSettings settings = settings();
		assertEquals(List.of("group:stats", "zoom", "group:armor", "discord", "from_a_newer_flint"), settings.favorites());
		assertFalse(settings.dirty(), "carrying them writes nothing by itself");
		// A member favourited after the update (pinned as its own card) stays a member favourite: the carry ran once.
		settings.setFavorite("fps", true);
		assertTrue(settings.save());
		JsonObject library = JsonParser.parseString(Files.readString(file())).getAsJsonObject().getAsJsonObject("library");
		assertTrue(library.get(ControlSettings.GROUPED_MARKER).getAsBoolean());
		ControlSettings again = settings();
		assertEquals(List.of("group:stats", "zoom", "group:armor", "discord", "from_a_newer_flint", "fps"), again.favorites());
		// Every carried key is a grid card's favourite key.
		Catalog catalog = Catalog.get();
		for (String key : List.of("group:stats", "group:armor")) {
			assertTrue(catalog.cards().stream().anyMatch(m -> m.favoriteKey().equals(key)), key);
		}
		assertTrue(catalog.cards().stream().anyMatch(m -> m.favoriteKey().equals("zoom")), "Zoom stays a card of its own");
	}

	@Test
	void aNewFileHasNothingToCarry() {
		ControlSettings settings = settings();
		assertEquals(List.of(), settings.favorites());
		settings.setFavorite("ping", true);
		assertTrue(settings.save());
		assertEquals(List.of("ping"), settings().favorites(), "a member favourited in 1.0.9 is kept as it is");
	}

	@Test
	void carriedKeepsTheOrderAndMergesMembersOfOneCard() {
		Map<String, String> moves = Map.of("fps", "group:stats", "ping", "group:stats", "keystrokes", "group:inputdisplay");
		assertEquals(List.of("group:inputdisplay", "zoom", "group:stats"),
			CatalogKeys.carried(List.of("keystrokes", "zoom", "fps", "ping"), moves));
		assertEquals(List.of(), CatalogKeys.carried(List.of(), moves));
		assertEquals(List.of("zoom"), CatalogKeys.carried(List.of("zoom"), Map.of()), "no moves: unchanged");
	}

	/** Overlay's fire was Normal, Low or Hidden before 1.0.9; an old share code still imports with the same flames. */
	@Test
	void anOldShareCodesFireChoiceBecomesTheNewSliders() {
		LayoutStore store = new LayoutStore(config, new ControlSettings(config, JsonStoreTest.CLOCK), JsonStoreTest.CLOCK);
		for (String[] c : new String[][] {{"normal", "0", "100"}, {"low", "-0.3", "100"}, {"hidden", "-0.3", "0"}}) {
			String payload = "{\"schema\":1,\"name\":\"Old " + c[0] + "\",\"modules\":{\"overlay\":{\"enabled\":true,\"settings\":{\"fire\":\"" + c[0]
				+ "\"}}}}";
			LayoutResult made = store.importCode(oldCode(payload));
			assertTrue(made.succeeded(), String.valueOf(made.error()));
			Layout copy = store.get(made.id());
			assertNotNull(copy);
			ModuleState overlay = copy.module(Overlay.ID);
			assertTrue(overlay.enabled(), c[0]);
			assertEquals(Float.parseFloat(c[1]), overlay.decimal(Overlay.FIRE_HEIGHT), 1e-6, c[0]);
			assertEquals(Integer.parseInt(c[2]), overlay.integer(Overlay.FIRE_OPACITY), c[0]);
		}
	}

	/** An old profile (module ids, on/off, settings, HUD places) reads the same: the grid changed only the cards. */
	@Test
	void anOldProfilesModuleIdsLoadUnchanged() {
		JsonObject root = JsonParser.parseString("""
			{"schema": 1, "name": "PvP 1.0.8", "modules": {
			  "fps": {"enabled": true, "hud": {"anchor": "TOP_RIGHT", "x": 12, "y": 30}},
			  "ping": {"enabled": true},
			  "chunk_counter": {"enabled": true},
			  "keystrokes": {"enabled": false},
			  "toast_control": {"enabled": true},
			  "clumps": {"enabled": true},
			  "zoom": {"enabled": true, "settings": {"zoomLevel": 9}}}}
			""").getAsJsonObject();
		Layout layout = LayoutCodec.read(root, "pvp");
		for (String id : List.of("fps", "ping", "chunk_counter", "toast_control", "clumps", "zoom")) {
			assertTrue(layout.module(id).enabled(), id + " stays on");
		}
		assertFalse(layout.module("keystrokes").enabled());
		assertEquals(HudPlacement.of(com.flintclient.client.control.hud.Anchor.TOP_RIGHT, 12, 30), layout.module("fps").placement());
		// Written back, every id is the same id (no module was renamed or merged).
		JsonObject written = LayoutCodec.toJson(layout);
		for (String id : List.of("fps", "ping", "chunk_counter", "keystrokes", "toast_control", "clumps", "zoom")) {
			assertTrue(written.getAsJsonObject("modules").has(id), id);
			assertNotNull(ModuleRegistry.find(id), id);
		}
		// And each finds its place in 1.0.9's menu: a grid card that holds it, or a settings page row.
		Catalog catalog = Catalog.get();
		for (String id : List.of("fps", "ping", "keystrokes", "zoom")) {
			assertNotNull(catalog.cardFor(id), id);
		}
		assertNotNull(catalog.pageFor("toast_control"));
		assertNotNull(catalog.pageFor("clumps"));
	}

	/** A code as Flint made them before 1.0.9 (the same packing as {@link ShareCodes}): three salt bytes, then raw deflate. */
	private static String oldCode(String json) {
		byte[] in = json.getBytes(StandardCharsets.UTF_8);
		Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION, true);
		deflater.setInput(in);
		deflater.finish();
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.writeBytes(new byte[] {1, 2, 3});
		byte[] buffer = new byte[4096];
		while (!deflater.finished()) {
			out.write(buffer, 0, deflater.deflate(buffer));
		}
		deflater.end();
		return ShareCodes.PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray());
	}
}

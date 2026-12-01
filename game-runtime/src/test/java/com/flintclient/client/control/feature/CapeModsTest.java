package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CapeModsTest {
	/** A game with exactly these Fabric mod ids loaded. */
	private static List<String> loadedWith(String... ids) {
		Set<String> loaded = Set.of(ids);
		return CapeMods.loaded(loaded::contains);
	}

	@Test
	void aCapeModLoadedInTheGameIsNamed() {
		assertEquals(List.of("Cosmetica"), loadedWith("fabricloader", "minecraft", "flintclient", "cosmetica"));
		assertEquals(List.of("MoreCosmetics"), loadedWith("morecosmetics"));
		assertEquals(List.of("MinecraftCapes"), loadedWith("minecraftcapes"), "its 1.8.9 (Ornithe) build has the same id");
	}

	@Test
	void theCapesModNoLongerCountsFlintDecidesAfterIt() {
		assertEquals(List.of(), loadedWith("capes", "fabric-api", "fabric-language-kotlin"), "the Capes mod gives way to a Flint cape");
		assertEquals(List.of("MinecraftCapes"), loadedWith("capes", "minecraftcapes"));
	}

	@Test
	void essentialNoLongerCountsFlintWinsOverIt() {
		assertEquals(List.of(), loadedWith("essential", "essential-container", "essential-loader"), "Flint's cosmetics win over Essential's");
		assertEquals(List.of("Cosmetica"), loadedWith("essential-container", "cosmetica"));
	}

	@Test
	void modsThatOnlyAnimateTheCapeOrChangeDownloadedSkinsNeverCount() {
		assertEquals(List.of(), loadedWith("waveycapes", "legacy-waveycapes", "elytra_physics", "skin_overrides", "customskinloader-bootstrap",
			"fabrictailor", "capecommand", "sodium", "flintclient"));
		assertEquals(List.of(), loadedWith(), "a game without mods");
		assertEquals(List.of(), loadedWith("capes-addon", "essentials"), "ids match whole");
	}

	@Test
	void severalAreNamedInTheListsOrderEachOnce() {
		assertEquals(List.of("Cosmetica", "MinecraftCapes", "Custom Capes"),
			loadedWith("minecraftcapes", "capesmod", "cosmetica-core", "cosmetica", "ep-custom-capes", "essential"));
	}

	@Test
	void theNoticeSaysWhichModsAreOnAndWhatToDo() {
		assertEquals("A cape mod is on", CapeMods.noticeTitle(List.of("Cosmetica")));
		assertEquals("The Cosmetica mod is on in this game and can hide your Flint cape here. Turn that mod off in the Flint app to see your cape.",
			CapeMods.notice(List.of("Cosmetica")));
		assertEquals("Cape mods are on", CapeMods.noticeTitle(List.of("Cosmetica", "MoreCosmetics")));
		assertEquals("The Cosmetica and MoreCosmetics mods are on in this game and can hide your Flint cape here. Turn those mods off in the Flint app to "
			+ "see your cape.", CapeMods.notice(List.of("Cosmetica", "MoreCosmetics")));
		assertEquals("The Cosmetica mod is on and can hide your Flint cape in this game.", CapeMods.hint(List.of("Cosmetica")));
		assertEquals("The Cosmetica, MoreCosmetics and SkinMC mods are on and can hide your Flint cape in this game.",
			CapeMods.hint(List.of("Cosmetica", "MoreCosmetics", "SkinMC")));
	}

	@Test
	void theListIsWellFormed() {
		Set<String> seen = new HashSet<>();
		for (CapeMods.Known mod : CapeMods.KNOWN) {
			assertTrue(!mod.name().isBlank() && !mod.ids().isEmpty(), mod.name());
			for (String id : mod.ids()) {
				assertTrue(id.matches("[a-z0-9_-]+"), id + ": Fabric mod ids are lower case");
				assertTrue(seen.add(id), id + " is listed twice");
			}
		}
	}
}

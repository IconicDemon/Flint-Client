package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.ModuleDescriptor;
import com.flintclient.client.control.model.ModuleRegistry;
import com.flintclient.client.control.model.SettingDescriptor;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** 1.0.9's mod grid (mod-consolidation.md): about 40 cards, group cards made of their members, every module and setting kept. */
class CatalogGroupsTest {
	private final Catalog catalog = Catalog.get();

	/** The grid in the proposal's order (section 4). */
	private static final List<String> GRID = List.of("stats", "position", "clocktimers", "textinfo", "playermodelgroup", "minecrafthud",
		"armor", "itemseffects", "inputdisplay", "combatstats", "musicplayergroup", "viewmodel", "crosshairgroup", "hitfeedback", "hitbox",
		"nametagsgroup", "teamtracker", "totem", "togglesprint", "zoom", "cameragroup", "lighting", "fogcustomizer", "skyweather", "picture",
		"glint", "particles", "droppeditems", "playerlook", "worldoverlays", "maps", "backups", "chat", "streamermodegroup",
		"inventorygroup", "capture", "screens", "sounds", "fightcoach", "hypixelgroup");

	private List<Catalog.Section> gridAndPages() {
		List<Catalog.Section> all = new ArrayList<>();
		catalog.cards().forEach(m -> all.addAll(m.sections()));
		catalog.pages().forEach(p -> all.addAll(p.sections()));
		return all;
	}

	/** Whether a module is listed at all on this line: usable, has something to do here, and not a season's while none is on. */
	private boolean listed(ModuleDescriptor module) {
		return module.status().usable() && Catalog.onLine(module) && (catalog.modFor(module.id()) != null || catalog.pageFor(module.id()) != null);
	}

	@Test
	void theGridIsAboutFortyCardsUnderTheNewChips() {
		assertEquals(List.of("New", "HUD", "PvP", "Visual", "Camera", "World", "Utility", "Hypixel"),
			Arrays.stream(Catalog.Category.values()).map(Catalog.Category::label).toList());
		List<String> keys = catalog.cards().stream().map(Catalog.Mod::key).toList();
		// Every card of the proposal that has a member in this build, in its order, and nothing else (Fight Coach needs a fight tool).
		List<String> expected = new ArrayList<>(GRID);
		if (catalog.cards().stream().noneMatch(m -> m.key().equals("fightcoach"))) {
			expected.remove("fightcoach");
			assertTrue(List.of("fight_highlights", "fight_progress", "fight_review", "lag_source").stream().noneMatch(id -> catalog.modFor(id) != null));
		}
		assertEquals(expected, keys);
		assertTrue(keys.size() >= 39 && keys.size() <= 40, "about 40 cards instead of about 139: " + keys.size());
		assertEquals(keys.size(), new HashSet<>(keys).size());
		Map<Catalog.Category, Integer> chips = new HashMap<>();
		for (Catalog.Mod m : catalog.cards()) {
			m.categories().forEach(c -> chips.merge(c, 1, Integer::sum));
		}
		assertEquals(11, chips.get(Catalog.Category.HUD));
		assertEquals(9, chips.get(Catalog.Category.PVP));
		assertEquals(9, chips.get(Catalog.Category.VISUAL));
		assertEquals(2, chips.get(Catalog.Category.CAMERA));
		assertEquals(2, chips.get(Catalog.Category.WORLD));
		assertEquals(1, chips.get(Catalog.Category.HYPIXEL));
		assertTrue(catalog.card("zoom").in(Catalog.Category.PVP) && catalog.card("zoom").in(Catalog.Category.CAMERA), "Zoom is in both");
		for (Catalog.Mod m : catalog.cards()) {
			assertFalse(m.categories().isEmpty(), m.key() + " is under a chip");
			assertFalse(m.description().isEmpty(), m.key());
			assertTrue(m.tagline() == null || m.tagline().length() <= 26, m.key() + ": " + m.tagline());
			assertFalse(m.members().isEmpty(), m.key());
		}
	}

	@Test
	void everyModuleIsInExactlyOneGroupOrPage() {
		Map<String, Integer> homes = new HashMap<>();
		for (Catalog.Mod m : catalog.cards()) {
			for (ModuleDescriptor member : m.members()) {
				homes.merge(member.id(), 1, Integer::sum);
			}
		}
		for (Catalog.Page p : catalog.pages()) {
			for (Catalog.Section s : p.sections()) {
				for (Catalog.Row r : s.rows()) {
					if (r.toggle()) {
						homes.merge(r.module().id(), 1, Integer::sum);
					}
				}
			}
		}
		for (ModuleDescriptor module : ModuleRegistry.all()) {
			assertEquals(listed(module) ? 1 : 0, homes.getOrDefault(module.id(), 0), module.id());
		}
		// Each grid card is one of the proposal's: no module fell back to a card of its own.
		catalog.cards().forEach(m -> assertTrue(GRID.contains(m.key()), m.key()));
	}

	@Test
	void everyFlintSettingAppearsExactlyOnceOnTheGridAndPages() {
		Map<SettingDescriptor<?>, Integer> seen = new IdentityHashMap<>();
		for (Catalog.Section s : gridAndPages()) {
			for (Catalog.Row r : s.rows()) {
				if (r.setting() != null && !r.look()) {
					seen.merge(r.setting(), 1, Integer::sum);
				}
			}
		}
		for (ModuleDescriptor module : ModuleRegistry.all()) {
			for (com.flintclient.client.control.model.SettingSection section : module.sections()) {
				int expected = !listed(module) || module.ownPage() && !section.title().equals("Mod") ? 0 : 1;
				for (SettingDescriptor<?> setting : section.settings()) {
					assertEquals(expected, seen.getOrDefault(setting, 0), module.id() + "/" + setting.id());
				}
			}
		}
		for (SettingDescriptor<?> global : Catalog.GLOBALS) {
			// Rows only 1.8.9 needs (Modern key handling) are left out on the lines these tests run on.
			int expected = Catalog.ON_THEME_PAGE.contains(global) && !seen.containsKey(global)
				|| com.flintclient.client.control.model.GameOptions.LEGACY_ONLY.contains(global) ? 0 : 1;
			assertEquals(expected, seen.getOrDefault(global, 0), "global/" + global.id());
		}
	}

	@Test
	void aGroupCardIsItsMembersEachWithItsOwnSwitch() {
		Catalog.Mod stats = catalog.card("stats");
		assertTrue(stats.group());
		assertNull(stats.module(), "a group has no one switch");
		assertEquals("group:stats", stats.favoriteKey());
		assertEquals("FPS, ping, TPS and memory", stats.tagline());
		List<String> ids = stats.members().stream().map(ModuleDescriptor::id).toList();
		assertEquals(List.of("fps", "ping", "tps", "memory_usage"), ids.subList(0, 4));
		assertEquals(stats.members().size(), stats.sections().size(), "one section per member");
		for (int i = 0; i < stats.sections().size(); i++) {
			Catalog.Section s = stats.sections().get(i);
			ModuleDescriptor member = stats.members().get(i);
			assertSame(member, s.member(), s.title());
			// Titled with the member's card name, its rows as its card had them (its sections are the parts).
			Catalog.Mod own = catalog.modFor(member.id());
			assertEquals(own.name(), s.title());
			assertEquals(own.sections(), s.parts());
			assertEquals(own.sections().stream().flatMap(p -> p.rows().stream()).toList(), s.rows());
		}
		assertEquals("System Resources", stats.sections().get(3).title(), "the name players know");
		// A single card is its module's card, under its grid name.
		Catalog.Mod lighting = catalog.card("lighting");
		assertFalse(lighting.group());
		assertEquals("Lighting", lighting.name());
		assertSame(ModuleRegistry.get("lighting"), lighting.module());
		assertEquals(List.of(lighting.module()), lighting.members());
		assertEquals("lighting", lighting.favoriteKey(), "a single card keeps its module's favourite");
		assertEquals(catalog.modFor("lighting").sections(), lighting.sections());
	}

	@Test
	void searchFindsAGroupByItsMembersAndTheirOldCardNames() {
		Catalog.Mod stats = catalog.cardFor("fps");
		assertNotNull(stats);
		assertEquals("stats", stats.key());
		assertTrue(stats.searchText().contains("fps"));
		assertTrue(stats.searchText().contains("system resources"), "the old card's name");
		assertTrue(stats.searchText().contains("memory usage"), "the module's name");
		assertEquals("cameragroup", catalog.cardFor("freelook").key());
		assertTrue(catalog.cardFor("freelook").searchText().contains("perspective"), "Perspective was Freelook's card");
		assertEquals("zoom", catalog.cardFor("zoom").key());
		assertNull(catalog.cardFor("clumps"), "Clumps is a Performance row, not a card");
	}

	@Test
	void viewModelHasHandsSwingShieldFireOverlaysAndTotem() {
		Catalog.Mod vm = catalog.card("viewmodel");
		assertEquals("View Model", vm.name());
		assertEquals(List.of("Hand & Items", "Swing & Animations", "Shield", "Fire", "Screen Overlays", "Totem"),
			vm.sections().stream().map(Catalog.Section::title).toList());
		assertEquals(List.of("view_model", "animations", "shield_status", "overlay"), vm.members().stream().map(ModuleDescriptor::id).toList());
		ModuleDescriptor overlay = ModuleRegistry.get("overlay");
		Catalog.Section fire = vm.sections().get(3);
		assertSame(overlay, fire.member(), "Fire's switch is Overlay's");
		assertSame(overlay, vm.sections().get(4).member());
		Set<String> fireRows = new HashSet<>();
		fire.rows().forEach(r -> fireRows.add(r.setting() == null ? "" : r.setting().id()));
		assertTrue(fireRows.containsAll(List.of("fireHeight", "fireOpacity", "fireResistanceHides")), fireRows.toString());
		assertTrue(vm.sections().get(4).rows().stream().anyMatch(r -> r.setting() != null && r.setting().id().equals("hidePumpkin")));
		Catalog.Section totem = vm.sections().get(5);
		assertNull(totem.member());
		assertEquals(1, totem.rows().size());
		assertEquals(Catalog.LINK, totem.rows().get(0).action(), "a shortcut to the Totem card, which keeps its settings");
		assertEquals("totem", totem.rows().get(0).module().id());
		assertNotNull(catalog.card("totem"), "Totem stays a card of its own");
	}

	@Test
	void groupsHideMembersALineDoesntRunAndHideWhenNoneIsLeft() {
		Set<String> missing = Set.of("custom_f3", "advancements_screen", "totem", "chunk_counter", "screenshot_uploader");
		Catalog line = catalog.on(new Catalog.Engine() {
			@Override
			public boolean runs(ModuleDescriptor module) {
				return !missing.contains(module.id());
			}

			@Override
			public boolean shows(Catalog.Row row) {
				return true;
			}
		});
		assertNull(line.card("screens"), "no member left: hidden");
		assertNull(line.card("totem"));
		Catalog.Mod stats = line.card("stats");
		assertFalse(stats.members().stream().anyMatch(m -> m.id().equals("chunk_counter")));
		assertFalse(stats.sections().stream().anyMatch(s -> s.title().equals("Chunk Counter")));
		assertEquals(catalog.card("stats").members().size() - 1, stats.members().size());
		assertFalse(line.card("viewmodel").sections().stream().anyMatch(s -> s.title().equals("Totem")), "no Totem to link to");
		Catalog.Mod capture = line.card("capture");
		if (capture != null) {
			// Recap alone (when the build has it): still the Capture group, with one member.
			assertTrue(capture.group());
			assertEquals(1, capture.members().size());
		}
		// Screens and Totem gone (and Capture, when the build has no Recap).
		assertEquals(catalog.cards().size() - 2 - (capture == null ? 1 : 0), line.cards().size());
	}

	@Test
	void membersOnCountsTheMembersSwitchedOn() {
		Catalog.Mod stats = catalog.card("stats");
		assertEquals(2, stats.membersOn(m -> m.id().equals("fps") || m.id().equals("tps")));
		assertEquals(0, stats.membersOn(m -> false));
		assertEquals(stats.members().size(), stats.membersOn(m -> true));
		assertEquals(1, catalog.card("zoom").membersOn(m -> true));
	}

	@Test
	void favouritesMoveFromEachGroupMemberToItsCard() {
		Map<String, String> moves = catalog.favoriteMoves();
		assertEquals("group:stats", moves.get("fps"));
		assertEquals("group:cameragroup", moves.get("freelook"));
		assertEquals("group:armor", moves.get("armor_bar"));
		assertNull(moves.get("zoom"), "a single card keeps its module id");
		assertNull(moves.get("discord"), "moved to a page: nothing to favourite");
		// The settings store reads the moves from the file alone; it agrees with the catalog.
		assertEquals(moves, CatalogKeys.favoriteMoves());
		for (Catalog.Mod m : catalog.cards()) {
			if (m.group()) {
				for (ModuleDescriptor member : m.members()) {
					assertEquals(m.favoriteKey(), moves.get(member.id()), member.id());
				}
			}
		}
	}

	@Test
	void aFavouriteShowsItsGroupItsSingleCardOrAPinnedMember() {
		assertSame(catalog.card("stats"), catalog.favorite("group:stats"));
		assertSame(catalog.card("zoom"), catalog.favorite("zoom"));
		// FPS favourited on its own (after 1.0.9): its own card, beside Stats.
		Catalog.Mod fps = catalog.favorite("fps");
		assertNotNull(fps);
		assertFalse(fps.group());
		assertEquals("FPS", fps.name());
		assertSame(ModuleRegistry.get("fps"), fps.module());
		assertNull(catalog.favorite("group:zoom"), "Zoom is no group");
		assertNull(catalog.favorite("from_a_newer_flint"));
	}

	@Test
	void everyGroupMemberIdIsAFlintModule() throws Exception {
		try (var in = Catalog.class.getResourceAsStream(Catalog.RESOURCE)) {
			var root = com.google.gson.JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
			for (var e : root.getAsJsonArray("mods")) {
				var o = e.getAsJsonObject();
				if (o.has("members")) {
					for (var id : o.getAsJsonArray("members")) {
						// Recap and Fight Highlights exist only in a build with Recap, Fight Review and Fight Progress with the fight tools.
						String m = id.getAsString();
						boolean gated = !com.flintclient.client.FlintFeatures.RECAP && (m.equals("flint_clips") || m.equals("fight_highlights"))
							|| !com.flintclient.client.FlintFeatures.FIGHT_TOOLS && (m.equals("fight_review") || m.equals("fight_progress"));
						assertTrue(gated || ModuleRegistry.find(m) != null, o.get("key") + ": " + m);
					}
				}
			}
		}
	}

	@Test
	void modelGapFixShowsOnlyWhereMinecraftHasGapsToFix() throws Exception {
		ModuleDescriptor gapFix = ModuleRegistry.get("model_gap_fix");
		assertEquals(com.flintclient.client.compat.McCompat.ITEM_MODEL_GAPS, Catalog.onLine(gapFix));
		assertEquals(Catalog.onLine(gapFix), Catalog.runs(gapFix));
		assertEquals(Catalog.onLine(gapFix), catalog.pageFor("model_gap_fix") != null);
		assertNull(catalog.cardFor("model_gap_fix"), "never a card");
		// The file itself (every line) puts it in Graphics › Picture.
		try (var in = Catalog.class.getResourceAsStream(Catalog.RESOURCE)) {
			Catalog all = Catalog.read(new InputStreamReader(in, StandardCharsets.UTF_8));
			Catalog.Page graphics = all.pageFor("model_gap_fix");
			assertNotNull(graphics);
			assertEquals("graphics", graphics.key());
			assertTrue(graphics.sections().stream().anyMatch(s -> s.title().equals("Picture")
				&& s.rows().stream().anyMatch(r -> r.toggle() && r.module() == gapFix)));
		}
	}
}

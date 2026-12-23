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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The shipped catalog: the reference's structure, and every Flint setting and module reachable exactly once. */
class CatalogTest {
	private final Catalog catalog = Catalog.get();

	private List<Catalog.Section> everySection() {
		List<Catalog.Section> all = new ArrayList<>();
		catalog.mods().forEach(m -> all.addAll(m.sections()));
		catalog.pages().forEach(p -> all.addAll(p.sections()));
		return all;
	}

	@Test
	void theTabsAndCategoriesAreTheReferences() {
		assertEquals(List.of("General", "Performance", "Cosmetic", "Graphics", "Social", "Theme"), catalog.pages().stream().map(Catalog.Page::name).toList());
		// The reference's 94, less Voice and Emotes (other companies' services), and Music Player.
		// Plus Streamer Mode and Visual Polish, Flint's own. Less the eight that moved onto the settings pages in 1.0.9.
		assertEquals(87, catalog.mods().stream().filter(m -> !m.extra()).count());
		assertEquals(catalog.mods().size(), catalog.mods().stream().map(Catalog.Mod::key).distinct().count());
		assertEquals("Animations", catalog.mods().stream().filter(m -> !m.extra()).findFirst().orElseThrow().name());
		// Sorted by the reference's key: "Custom Crosshair" comes before "Custom F3" (crosshair < customf3).
		List<String> names = catalog.mods().stream().map(Catalog.Mod::name).toList();
		assertTrue(names.indexOf("Custom Crosshair") < names.indexOf("Custom F3"));
		assertTrue(catalog.mod("keystrokes").in(Catalog.Category.HUD));
		assertTrue(catalog.mod("armorstatus").in(Catalog.Category.PVP));
		assertTrue(catalog.mod("hypixel").in(Catalog.Category.HYPIXEL));
		assertFalse(catalog.mod("zoom").in(Catalog.Category.HUD));
	}

	@Test
	void musicPlayerClosesTheListAsTheNewHudMod() {
		Catalog.Mod music = catalog.mods().getLast();
		assertEquals("musicplayer", music.key(), "the last card, after the alphabetical ones");
		assertEquals("Music Player", music.name());
		assertSame(com.flintclient.client.control.model.ModuleRegistry.get(com.flintclient.client.control.model.mods.MusicMods.MusicPlayer.ID),
			music.module());
		assertTrue(music.in(Catalog.Category.HUD));
		assertTrue(music.in(Catalog.Category.NEW));
		// 1.0.8: four open sections (what most players change), the rest folded.
		assertEquals(List.of("Mod", "Player", "On the Card", "Look", "Keys", "More in Flint · Island Themes", "More in Flint · Advanced",
			"More in Flint · HUD Style"), music.sections().stream().map(Catalog.Section::title).toList());
		// Whatever a line runs, it stays last there (1.8.9 lists only its mods, Music Player among them).
		Catalog only = catalog.on(new Catalog.Engine() {
			@Override
			public boolean runs(com.flintclient.client.control.model.ModuleDescriptor module) {
				return module.id().equals("fps") || module.id().equals("zoom") || module.id().equals("music_player");
			}

			@Override
			public boolean shows(Catalog.Row row) {
				return true;
			}
		});
		assertEquals(List.of("fps", "zoom", "musicplayer"), only.mods().stream().map(Catalog.Mod::key).toList());
	}

	@Test
	void aComingModsRowsDontWorkSoTheirSettingsStayOnTheirOwnCards() {
		for (Catalog.Mod m : catalog.mods()) {
			if (m.module() == null) {
				m.sections().forEach(s -> s.rows().forEach(r -> assertFalse(r.inFlint(), m.name() + ": " + r.label())));
			}
		}
		// Animations names Damage Tint's switch and Hurt Cam's strength; both keep their own cards.
		assertNotNull(catalog.mod("damage_tint").module());
		assertTrue(catalog.mod("hurt_cam").sections().stream().anyMatch(s -> s.rows().stream().anyMatch(r -> r.setting() != null)));
	}

	@Test
	void everyFlintSettingAppearsExactlyOnce() {
		Map<SettingDescriptor<?>, Integer> seen = new IdentityHashMap<>();
		for (Catalog.Section s : everySection()) {
			for (Catalog.Row r : s.rows()) {
				if (r.setting() != null) {
					seen.merge(r.setting(), 1, Integer::sum);
				}
			}
		}
		for (ModuleDescriptor module : ModuleRegistry.all()) {
			for (com.flintclient.client.control.model.SettingSection section : module.sections()) {
				// A module whose page is its own panel (Item Customizer) shows its settings there; only its Mod section is rows. A module
				// with nothing to do on this line (Model Gap Fix on 26.x) isn't listed here.
				int expected = !Catalog.onLine(module) || module.ownPage() && !section.title().equals("Mod") ? 0 : 1;
				for (SettingDescriptor<?> setting : section.settings()) {
					assertEquals(expected, seen.getOrDefault(setting, 0), module.id() + "/" + setting.id());
				}
			}
		}
		for (SettingDescriptor<?> global : Catalog.GLOBALS) {
			// The Theme page shows its sounds; General lists them only where a reference row names one. A row only 1.8.9 needs
			// (Modern key handling) is left out on every other line (the 1.8.9 ModulesTest checks it is there).
			int expected = Catalog.ON_THEME_PAGE.contains(global) && !seen.containsKey(global)
				|| com.flintclient.client.control.model.GameOptions.LEGACY_ONLY.contains(global) ? 0 : 1;
			assertEquals(expected, seen.getOrDefault(global, 0), "global/" + global.id());
		}
	}

	@Test
	void theGraphicsTabMirrorsEachOfMinecraftsVideoOptionsOnce() {
		Catalog.Page graphics = catalog.pages().stream().filter(p -> p.key().equals("graphics")).findFirst().orElseThrow();
		// 1.0.9: Display, Quality, Picture (Render quality; Model Gap Fix where it has gaps to fix), Clear view, one Blur group, Comfort.
		assertEquals(List.of("Display", "Quality", "Picture", "Clear view", "Blur", "Comfort"), graphics.sections().stream().map(Catalog.Section::title).toList());
		// Performance is a tab of its own (a preset, frame rate, distances, 1.0.9: Clumps' XP orbs, the background), every row a real
		// setting or a mod's switch.
		Catalog.Page performance = catalog.pages().stream().filter(p -> p.key().equals("performance")).findFirst().orElseThrow();
		assertNull(performance.unavailable());
		assertEquals(List.of("Preset", "Frame rate", "World", "Entities", "In the background"), performance.sections().stream().map(Catalog.Section::title).toList());
		performance.sections().forEach(s -> s.rows().forEach(r -> assertTrue((r.global() || r.module() != null) && r.inFlint(), r.label())));
		Map<SettingDescriptor<?>, Integer> seen = new IdentityHashMap<>();
		for (Catalog.Section s : everySection()) {
			for (Catalog.Row r : s.rows()) {
				if (r.minecraft()) {
					seen.merge(r.setting(), 1, Integer::sum);
				}
			}
		}
		for (SettingDescriptor<?> option : com.flintclient.client.control.model.VideoOptions.ALL) {
			assertEquals(1, seen.getOrDefault(option, 0), option.id());
		}
		// A Graphics row is a setting, or a way to the mod that does more (Lighting past 100 %, the GUI Scale mod's half steps).
		graphics.sections().forEach(s -> s.rows().forEach(r -> assertTrue(r.global() || r.module() != null, r.label())));
	}

	@Test
	void blurFullscreenAndTheBackgroundEachHaveOnePlace() {
		Catalog.Page graphics = catalog.pages().stream().filter(p -> p.key().equals("graphics")).findFirst().orElseThrow();
		Catalog.Page performance = catalog.pages().stream().filter(p -> p.key().equals("performance")).findFirst().orElseThrow();
		// Fullscreen: one choice (Windowed / Borderless / Exclusive) in Graphics › Display; no Borderless switch anywhere.
		Catalog.Section display = graphics.sections().get(0);
		assertSame(com.flintclient.client.control.model.VideoOptions.FULLSCREEN_MODE, display.rows().get(0).setting());
		for (Catalog.Section s : everySection()) {
			for (Catalog.Row r : s.rows()) {
				assertFalse(r.setting() == com.flintclient.client.control.model.GameOptions.BORDERLESS_FULLSCREEN, s.title() + ": " + r.label());
				assertFalse(r.setting() == com.flintclient.client.control.model.VideoOptions.FULLSCREEN, s.title() + ": " + r.label());
			}
		}
		// Blur: every blur control of the pages is in Graphics › Blur.
		Catalog.Section blur = graphics.sections().stream().filter(s -> s.title().equals("Blur")).findFirst().orElseThrow();
		List<Object> blurs = new java.util.ArrayList<>();
		blur.rows().forEach(r -> blurs.add(r.setting() != null ? r.setting() : r.module()));
		assertTrue(blurs.containsAll(List.of(com.flintclient.client.control.model.GameOptions.MENU_BLUR,
			com.flintclient.client.control.store.ControlSettings.TRANSITION_BLUR, com.flintclient.client.control.store.ControlSettings.GAMEPLAY_BLUR,
			ModuleRegistry.get(com.flintclient.client.control.model.mods.VisualMods.MotionBlur.ID))), blurs.toString());
		for (Catalog.Page p : catalog.pages()) {
			for (Catalog.Section s : p.sections()) {
				if (s != blur) {
					s.rows().forEach(r -> assertFalse(r.setting() == com.flintclient.client.control.model.GameOptions.MENU_BLUR
						|| r.setting() == com.flintclient.client.control.store.ControlSettings.TRANSITION_BLUR, p.name() + " › " + s.title()));
				}
			}
		}
		// The background: one section, whose rows are Dynamic FPS's where it runs and Flint's own limiter where not.
		Catalog.Section background = performance.sections().get(4);
		assertEquals(List.of(com.flintclient.client.control.model.VideoOptions.UNFOCUSED_FPS, com.flintclient.client.control.model.VideoOptions.UNFOCUSED_VOLUME,
			com.flintclient.client.control.model.VideoOptions.MINIMIZED_PAUSED, com.flintclient.client.control.model.VideoOptions.IDLE_AFTER,
			com.flintclient.client.control.model.VideoOptions.IDLE_FPS), background.rows().stream().map(Catalog.Row::setting).toList());
		for (Catalog.Section s : everySection()) {
			for (Catalog.Row r : s.rows()) {
				assertFalse(r.setting() == com.flintclient.client.control.model.GameOptions.LIMIT_UNFOCUSED || r.setting() == com.flintclient.client.control.model.GameOptions.IDLE_MINUTES
					|| r.setting() == com.flintclient.client.control.model.GameOptions.INACTIVE_FPS, s.title() + ": " + r.label());
			}
		}
	}

	@Test
	void theGeneralTabHasFlintsOwnSectionsAndItsButtonsAndShortcutsWork() {
		Catalog.Page general = catalog.pages().get(0);
		List<String> titles = general.sections().stream().map(Catalog.Section::title).toList();
		// 1.0.9: General's sub-sections, in the Settings nav's order (the profile's HUD look right after HUD).
		assertEquals(List.of("Menu", "Keys", "Gameplay", "Screens", "HUD", "HUD look", "Notifications", "Privacy", "Cosmetics", "Servers and worlds",
			"Profiles", "Folders"), titles);
		List<Catalog.Row> rows = general.sections().stream().flatMap(s -> s.rows().stream()).toList();
		// 1.0.9: Discord has no card; its switch is a row here (the Social shortcut to its card went with it).
		Catalog.Row discord = rows.stream().filter(r -> r.module() != null && r.module().id().equals("discord") && r.toggle()).findFirst().orElseThrow();
		assertEquals("Discord status", discord.label());
		assertFalse(rows.stream().anyMatch(r -> Catalog.LINK.equals(r.action()) && r.module().id().equals("discord")));
		assertTrue(rows.stream().anyMatch(r -> "screenshots".equals(r.action()) && r.inFlint()));
		// Nothing on General is one of Minecraft's options (those are on Graphics).
		assertFalse(rows.stream().anyMatch(Catalog.Row::minecraft));
	}

	/** 1.0.9: the eleven mods that don't need a card of their own are rows on the page players look for them on, every option kept. */
	@Test
	void theMovedModsLiveOnTheirPagesWithEveryOption() {
		Map<String, String> moved = new java.util.LinkedHashMap<>();
		moved.put("gui_scale", "graphics");
		moved.put("menu_blur", "graphics");
		moved.put("model_gap_fix", "graphics");
		moved.put("dark_mode", "theme");
		moved.put("keybind_search", "general");
		moved.put("toast_control", "general");
		moved.put("discord", "general");
		moved.put("reconnect", "general");
		moved.put("cull_logs", "general");
		moved.put("pack_organizer", "general");
		moved.put("clumps", "performance");
		for (Map.Entry<String, String> e : moved.entrySet()) {
			ModuleDescriptor module = ModuleRegistry.get(e.getKey());
			assertTrue(catalog.mods().stream().noneMatch(m -> m.module() == module), e.getKey() + " has no card");
			if (!Catalog.onLine(module)) {
				assertNull(catalog.pageFor(e.getKey()), e.getKey() + " has nothing to do on this line");
				continue;
			}
			Catalog.Page page = catalog.pageFor(e.getKey());
			assertNotNull(page, e.getKey() + " is switched from a page");
			assertEquals(e.getValue(), page.key(), e.getKey());
			// Its switch and every one of its settings in the same section.
			Catalog.Section home = page.sections().stream().filter(s -> s.rows().stream().anyMatch(r -> r.toggle() && r.module() == module))
				.findFirst().orElseThrow();
			for (SettingDescriptor<?> setting : module.settings()) {
				assertTrue(home.rows().stream().anyMatch(r -> r.setting() == setting), e.getKey() + "/" + setting.id() + " in " + home.title());
			}
		}
		// 1.0.9: Entities opens with Entity Culling's switches (hidden on 1.8.9), then Clumps' XP orbs.
		List<String> entities = catalog.page("performance").sections().stream().filter(s -> s.title().equals("Entities")).findFirst()
			.orElseThrow().rows().stream().map(Catalog.Row::label).toList();
		assertEquals("Hide entities behind walls", entities.get(0));
		assertTrue(entities.contains("Group XP orbs"), entities.toString());
	}

	@Test
	void everyFlintModuleIsSwitchedFromExactlyOnePlace() {
		Map<String, Integer> switches = new HashMap<>();
		for (Catalog.Mod m : catalog.mods()) {
			if (m.module() != null) {
				switches.merge(m.module().id(), 1, Integer::sum);
			}
		}
		for (Catalog.Section s : everySection()) {
			for (Catalog.Row r : s.rows()) {
				if (r.toggle()) {
					switches.merge(r.module().id(), 1, Integer::sum);
				}
			}
		}
		for (ModuleDescriptor module : ModuleRegistry.all()) {
			// A module Flint keeps switched off isn't listed, nor one with nothing to do on this line.
			assertEquals(module.status().usable() && Catalog.onLine(module) ? 1 : 0, switches.getOrDefault(module.id(), 0), module.id());
		}
	}

	@Test
	void everyHudLookFieldIsReachableExactlyOnce() {
		Map<String, Integer> looks = new HashMap<>();
		for (Catalog.Section s : everySection()) {
			for (Catalog.Row r : s.rows()) {
				if (r.look()) {
					looks.merge((r.module() != null ? r.module().id() : "profile") + "/" + r.setting().id(), 1, Integer::sum);
				}
			}
		}
		for (ModuleDescriptor module : ModuleRegistry.all()) {
			for (SettingDescriptor<?> field : com.flintclient.client.control.model.Appearance.FIELDS) {
				int expected = Catalog.panelLook(module) && !Catalog.ownColors(module, field) ? 1 : 0;
				assertEquals(expected, looks.getOrDefault(module.id() + "/" + field.id(), 0), module.id() + " " + field.id());
			}
		}
		for (SettingDescriptor<?> field : com.flintclient.client.control.model.Appearance.FIELDS) {
			int expected = field == com.flintclient.client.control.model.Appearance.SHOW_LABEL ? 0 : 1;
			assertEquals(expected, looks.getOrDefault("profile/" + field.id(), 0), "profile " + field.id());
		}
		// Coordinates' keys colour is Flint's accent: the reference row drives it.
		assertTrue(catalog.mod("coordinates").sections().stream().flatMap(s -> s.rows().stream())
			.anyMatch(r -> r.label().equals("Keys Color") && r.look() && r.setting().id().equals("accentColor")));
	}

	@Test
	void boundRowsUseTheSameKindOfControl() {
		for (Catalog.Section s : everySection()) {
			for (Catalog.Row r : s.rows()) {
				if (r.toggle()) {
					assertEquals("toggle", r.kind(), r.label());
				} else if (r.setting() != null) {
					assertEquals(Catalog.kindOf(r.setting()), r.kind(), r.label() + " -> " + r.setting().id());
				}
			}
		}
	}

	@Test
	void aWorkingModOrTabListsOnlyWhatFlintRuns() {
		for (Catalog.Mod m : catalog.mods()) {
			if (m.module() != null) {
				for (Catalog.Section s : m.sections()) {
					assertFalse(s.rows().isEmpty(), m.name() + ": " + s.title());
					s.rows().forEach(r -> assertTrue(r.inFlint(), m.name() + ": " + r.label()));
				}
			}
		}
		for (Catalog.Page p : catalog.pages()) {
			if (p.unavailable() == null) {
				p.sections().forEach(s -> s.rows().forEach(r -> assertTrue(r.inFlint(), p.name() + ": " + r.label())));
			}
		}
		Catalog.Mod fps = catalog.mod("fps");
		assertNotNull(fps.module());
		// FPS's reference rows stay in the reference's order, with Flint's other FPS settings after them.
		assertEquals(Catalog.MORE, fps.sections().get(fps.sections().size() - 1).title().substring(0, Catalog.MORE.length()));
	}

	@Test
	void unavailableThingsHaveNoControlAndSayWhy() {
		// A mod that needs another company's service isn't listed at all.
		assertNull(catalog.mod("voice"));
		assertNull(catalog.mod("emotes"));
		// Tier Tagger is Flint's own port of TierTagger.
		assertNotNull(catalog.mod("tiertagger").module());
		Catalog.Page social = catalog.pages().stream().filter(p -> p.key().equals("social")).findFirst().orElseThrow();
		assertNotNull(social.unavailable());
		for (Catalog.Section s : everySection()) {
			for (Catalog.Row r : s.rows()) {
				assertFalse(r.unavailable() != null && r.inFlint(), r.label() + " is unavailable but has a control");
			}
		}
		catalog.mods().forEach(m -> assertNull(m.unavailable(), m.name()));
	}

	@Test
	void labelsNeverNameTheReferenceClient() {
		for (Catalog.Mod m : catalog.mods()) {
			assertFalse(m.name().contains("Dawn"), m.name());
		}
		for (Catalog.Section s : everySection()) {
			assertFalse(s.title().contains("Dawn"), s.title());
			for (Catalog.Row r : s.rows()) {
				assertFalse(r.label().contains("Dawn"), r.label());
			}
		}
	}
}

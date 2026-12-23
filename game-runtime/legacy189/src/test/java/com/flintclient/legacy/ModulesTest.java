package com.flintclient.legacy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.Appearance;
import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.control.rshift.Catalog;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import com.flintclient.legacy.shared.Engine189;
import com.flintclient.legacy.shared.Migration189;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The 1.8.9 mods as backends of the shared modules: each binds only its own shared module's settings (or fields of its HUD look),
 * its card comes from the Right Shift catalog, and the shared menu on 1.8.9 ({@link Engine189}) lists exactly these mods, each with
 * only the rows its backend honours.
 */
class ModulesTest {
	private static Modules modules;
	/** Render and camera tweaks 1.8.9 got in round 13. */
	private static final List<String> R13_RENDER = Arrays.asList("fov_changer", "overlay", "weather_changer", "damage_tint", "fog_customizer", "camera", "particle_changer", "snaplook", "auto_perspective", "autohide_hud", "chunk_borders", "hitbox", "titles", "boss_bar", "2d_items");

	@BeforeAll
	static void make() {
		modules = new Modules();
	}

	@Test
	void eachMod189IsTheBackendOfOneSharedModule() {
		Set<String> ids = new HashSet<String>();
		for (Module m : modules.all()) {
			assertNotNull(m.descriptor, m.id);
			assertTrue(ids.add(m.id), "two backends of " + m.id);
		}
		Set<String> expected = new HashSet<String>(Migration189.SHARED_IDS.values());
		// Mods 1.8.9 got after its own settings file was retired: nothing of theirs to carry over.
		expected.add(com.flintclient.client.control.model.mods.MusicMods.MusicPlayer.ID);
		expected.add(com.flintclient.client.control.model.mods.MoreMods.UhcOverlay.ID);
		expected.add(com.flintclient.client.control.model.mods.HudMods.TntCountdown.ID);
		expected.add(com.flintclient.client.control.model.mods.MoreMods.Subtitles.ID);
		expected.add(com.flintclient.client.control.model.mods.VisualMods.ViewModel.ID);
		expected.add(com.flintclient.client.control.model.mods.StreamerMods.StreamerMode.ID);
		expected.add(com.flintclient.client.control.model.mods.VisualMods.VisualPolish.ID);
		if (com.flintclient.client.FlintFeatures.RECAP) {
			expected.add(com.flintclient.client.control.model.mods.ClipMods.Recap.ID);
		}
		// GUI Scale (half steps): GuiScale189 scales, this backend gives it its card (round 13: it had none, so 1.8.9 hid it).
		expected.add(com.flintclient.client.control.model.mods.VisualMods.GuiScale.ID);
		expected.add("auto_text");
		expected.add("backups");
		expected.add("cull_logs");
		expected.add("death_info");
		expected.add("item_despawn");
		expected.add("reconnect");
		expected.add("better_sounds");
		expected.add("menu_blur");
		expected.add("drop_prevention");
		expected.add("discord");
		expected.add("scrollable_tooltips");
		expected.add("player_model");
		expected.add("pack_display");
		expected.add("item_info");
		expected.add("damage_indicator");
		expected.add("jump_reset");
		expected.add("block_indicator");
		expected.add("horse_stats");
		expected.add("potion_counter");
		expected.add("playtime");
		expected.add("tps");
		expected.add("stopwatch");
		expected.add("momentum");
		expected.add("mousestrokes");
		expected.add("server_address");
		expected.add("height_limit");
		expected.add("memory_usage");
		expected.add("view_angles");
		expected.add("3d_skins");
		expected.add("wavy_capes");
		expected.add("glint");
		expected.add("chat");
		expected.add("tab_editor");
		expected.add("color_saturation");
		expected.add("time_changer");
		expected.add("hypixel");
		expected.addAll(R13_RENDER);
		// The small HUD modules of 1.0.5.
		expected.addAll(Arrays.asList("battery", "custom_text", "chunk_counter", "entity_counter", "weather_display", "block_above", "hud_shape",
			"analog_clock", "ender_chest", "player_head", "inventory", "lyrics"));
		// Winter Music (the winter event's title music).
		expected.add("winter_music");
		// Flint 1.0.8's training tools: Lag Source, Fight Review and Fight Progress (FlintFeatures.FIGHT_TOOLS; hidden in 1.0.8) and
		// (with Recap) Fight Highlights.
		boolean fightTools = com.flintclient.client.FlintFeatures.FIGHT_TOOLS;
		if (fightTools) {
			expected.add("fight_review");
		}
		expected.add("lag_source");
		if (fightTools) {
			expected.add("fight_progress");
		}
		if (com.flintclient.client.FlintFeatures.RECAP) {
			expected.add("fight_highlights");
		}
		// Kill Sounds and Tier Tagger, as on every line (1.0.8 evening).
		expected.add("kill_sounds");
		expected.add("tier_tagger");
		// Freelook and Health Indicators, as on every line (1.0.8).
		expected.add("freelook");
		expected.add("health_indicators");
		expected.add("team_tracker");
		// Hurt Cam and Hit Indicator, as on every line (1.0.8).
		expected.add("hurt_cam");
		expected.add("hit_color");
		// Armor Bar, as on every line (1.0.8).
		expected.add("armor_bar");
		assertEquals(expected, ids);
		assertEquals((com.flintclient.client.FlintFeatures.RECAP ? 94 : 92) - (fightTools ? 0 : 2) + R13_RENDER.size(), modules.all().size());
		assertEquals(modules.byId("fps"), modules.byId("fps"));
		assertEquals("animations", modules.byId("hitcolor").id, "an old 1.8.9 id still finds its mod");
	}

	@Test
	void everyBoundSettingIsItsModulesOrALookField() {
		List<Object> look = Arrays.asList((Object[]) Appearance.FIELDS);
		for (Module m : modules.all()) {
			for (Setting<?> s : m.settings()) {
				boolean own = m.descriptor.settings().contains(s.shared);
				assertTrue(own || look.contains(s.shared), m.id + " binds " + s.id + ", not one of its settings");
			}
			assertTrue(m.settings().contains(m.toggleKey), m.id + " has its toggle key");
		}
	}

	@Test
	void cardNamesComeFromTheCatalog() {
		for (Module m : modules.all()) {
			// 1.0.9: a mod that moved onto a settings page (Cull Logs, Discord, Reconnect, Menu Blur, GUI Scale) is a row there instead.
			assertTrue(Catalog.get().modFor(m.id) != null || Catalog.get().pageFor(m.id) != null, m.id + " has a card or a page row");
			assertFalse(m.name.isEmpty());
		}
		assertEquals("Custom Crosshair", modules.crosshair.name, "the catalog's card name");
	}

	/** Each mod's picture name is its card's (the shared menu draws {@code textures/mods/<card key>.png}), and the file ships. */
	@Test
	void eachPictureIsItsCardsAndExists() {
		for (Module m : modules.all()) {
			Catalog.Mod card = Catalog.get().modFor(m.id);
			if (card == null) {
				assertNotNull(Catalog.get().pageFor(m.id), m.id + " has a card or a page row");
				continue;
			}
			assertEquals(card.key(), m.picture, m.id + "'s picture is its card's");
			assertNotNull(ModulesTest.class.getResource("/assets/flintclient/textures/mods/" + m.picture + ".png"), m.picture + ".png ships");
		}
	}

	@Test
	void theMenuListsExactlyThe189ModsWithTheRowsTheirBackendsHonour() {
		Catalog all = Catalog.get();
		Catalog shown = all.on(new Engine189(modules));
		Set<String> listed = new HashSet<String>();
		for (Catalog.Mod mod : shown.mods()) {
			assertNotNull(mod.module(), mod.key() + " is a Flint module");
			Module backend = modules.byId(mod.module().id());
			assertNotNull(backend, mod.key() + " has a 1.8.9 backend");
			listed.add(backend.id);
			assertFalse(mod.sections().isEmpty(), mod.key() + " has rows");
			for (Catalog.Section section : mod.sections()) {
				assertFalse(section.rows().isEmpty(), mod.key() + ": empty section " + section.title());
				for (Catalog.Row row : section.rows()) {
					assertTrue(row.setting() == null || row.module() == null || modules.byId(row.module().id()).honours(row.setting()),
						mod.key() + ": " + row.label() + " isn't honoured on 1.8.9");
				}
			}
		}
		// 1.0.9: the mods that moved onto a settings page are switched from a row there.
		for (Catalog.Page page : shown.pages()) {
			for (Catalog.Section section : page.sections()) {
				for (Catalog.Row row : section.rows()) {
					if (row.toggle()) {
						assertNotNull(modules.byId(row.module().id()), row.label() + " has a 1.8.9 backend");
						assertTrue(listed.add(row.module().id()), row.module().id() + " is switched from one place");
					}
				}
			}
		}
		Set<String> ids = new HashSet<String>();
		for (Module m : modules.all()) {
			ids.add(m.id);
		}
		assertEquals(ids, listed, "every 1.8.9 mod has its card or page row, and no other mod is listed");
		assertTrue(all.mods().size() > shown.mods().size(), "mods without a 1.8.9 backend are hidden");
	}

	/** 1.0.9's grid on 1.8.9: the same group cards, each with the members 1.8.9 runs; Screens and Totem have none, so 38 cards. */
	@Test
	void theGridOn189HasEveryGroupButScreensAndTotem() {
		Catalog all = Catalog.get();
		Catalog shown = all.on(new Engine189(modules));
		Set<String> keys = new HashSet<String>();
		Set<String> members = new HashSet<String>();
		for (Catalog.Mod card : shown.cards()) {
			keys.add(card.key());
			assertFalse(card.members().isEmpty(), card.key() + " has a member here");
			for (com.flintclient.client.control.model.ModuleDescriptor m : card.members()) {
				assertNotNull(modules.byId(m.id()), card.key() + ": " + m.id() + " has a 1.8.9 backend");
				assertTrue(members.add(m.id()), m.id() + " is in one card");
			}
			if (card.group()) {
				assertEquals(card.members().size(), card.sections().stream().filter(s -> s.member() != null).map(s -> s.member()).distinct().count(),
					card.key() + ": one switch per member");
			}
		}
		assertFalse(keys.contains("screens"), "no 1.8.9 member");
		assertFalse(keys.contains("totem"), "no totems in 1.8.9");
		// Exactly the cards none of whose members 1.8.9 runs are hidden: Screens and Totem, and in a build without Recap or the
		// fight tools (FlintFeatures), Capture and Fight Coach too.
		Set<String> hidden = new HashSet<String>();
		for (Catalog.Mod card : all.cards()) {
			if (card.members().stream().noneMatch(m -> modules.byId(m.id()) != null)) {
				hidden.add(card.key());
			}
		}
		assertTrue(hidden.containsAll(Arrays.asList("screens", "totem")), hidden.toString());
		assertEquals(all.cards().size() - hidden.size(), shown.cards().size(), keys.toString());
		assertEquals(com.flintclient.client.FlintFeatures.RECAP, keys.contains("capture"), "Capture is Recap alone here");
		// Every 1.8.9 mod is a member of a card or a row of a settings page.
		for (Module m : modules.all()) {
			assertTrue(members.contains(m.id) || shown.pageFor(m.id) != null, m.id + " is reachable");
		}
	}

	@Test
	void flintsOwnPageHasTheClientSettings189Honours() {
		// As the game reads it on 1.8.9: with its engine set at start-up, so rows only 1.8.9 needs (Modern key handling) stay in.
		Catalog.engine(new Engine189(modules));
		Catalog shown;
		try {
			shown = Catalog.get();
		} finally {
			Catalog.engine(null);
		}
		Set<Object> rows = new HashSet<Object>();
		for (Catalog.Page page : shown.pages()) {
			for (Catalog.Section section : page.sections()) {
				for (Catalog.Row row : section.rows()) {
					if (row.global() && row.setting() != null && !row.minecraft()) {
						assertNotNull(modules.general.bound(row.setting()), row.label() + " is honoured on 1.8.9");
						rows.add(row.setting());
					}
				}
			}
		}
		assertTrue(rows.containsAll(Arrays.asList(GameOptions.MENU_KEY, GameOptions.MENU_SIZE, GameOptions.CLOCK_24H, GameOptions.MOD_KEYS,
			GameOptions.MODERN_KEYS, GameOptions.NO_HOTBAR_SCROLLING, GameOptions.NEXT_PROFILE_KEY)),
			rows.toString());
		// Each is kept in control-center.json, but the menu's key: Minecraft's binding, as on every line.
		for (Setting<?> s : modules.general.settings()) {
			assertTrue(s.shared == GameOptions.MENU_KEY || GameOptions.ALL.contains(s.shared), s.id + " is a stored client setting");
		}
	}
}

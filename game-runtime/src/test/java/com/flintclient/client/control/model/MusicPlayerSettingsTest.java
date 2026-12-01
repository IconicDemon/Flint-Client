package com.flintclient.client.control.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.mods.MusicMods.MusicPlayer;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

/**
 * Music Player's settings (round 11): their defaults look as before, the rows that wait for another setting say why, and a file
 * saved by an older Flint keeps its choices (the two hide switches become Show, the one Colors choice becomes Accent and Text).
 */
class MusicPlayerSettingsTest {
	private static ModuleState fresh() {
		return new ModuleState(ModuleRegistry.get(MusicPlayer.ID));
	}

	/** {@code json} read as the layout reader reads a module's settings, migrations included. */
	private static ModuleState read(String json) {
		JsonObject saved = JsonParser.parseString(json).getAsJsonObject();
		ModuleState m = fresh();
		for (SettingDescriptor<?> s : m.descriptor().settings()) {
			if (saved.has(s.id())) {
				m.setFromJson(s, saved.get(s.id()));
			}
		}
		ModuleMigrations.apply(m, saved);
		return m;
	}

	@Test
	void defaultsLookAsBefore() {
		ModuleState m = fresh();
		assertEquals(MusicPlayer.SHOW_WITH_SONG, m.option(MusicPlayer.SHOW), "hidden while nothing plays, as before");
		assertEquals(MusicPlayer.ACCENT_STYLE, m.option(MusicPlayer.ACCENT));
		assertEquals(MusicPlayer.TEXT_STYLE, m.option(MusicPlayer.TEXT));
		assertEquals(-1, m.integer(MusicPlayer.CORNER_RADIUS), "the style's own corners");
		assertEquals("Style", MusicPlayer.CORNER_RADIUS.format(-1));
		assertEquals(MusicPlayer.MOTION_CALM, m.option(MusicPlayer.MOTION));
		assertEquals(100, m.integer(MusicPlayer.ART_SIZE));
		assertEquals(2, m.integer(MusicPlayer.BAR_THICKNESS));
		assertEquals(150, m.integer(MusicPlayer.WIDTH));
		assertTrue(m.bool(MusicPlayer.DIM_PAUSED));
		for (String old : MusicPlayer.RETIRED) {
			assertNull(m.descriptor().setting(old), old + " is retired");
			assertTrue(ModuleMigrations.retiredKeys(m.descriptor()).contains(old));
		}
	}

	@Test
	void showDecidesWhenTheCardIsOnTheHud() {
		ModuleState m = fresh();
		assertTrue(MusicPlayer.shown(m, true, true));
		assertTrue(MusicPlayer.shown(m, true, false), "With a song: paused still shows");
		assertFalse(MusicPlayer.shown(m, false, false), "With a song: nothing playing hides it");
		m.set(MusicPlayer.SHOW, MusicPlayer.SHOW_ALWAYS);
		assertTrue(MusicPlayer.shown(m, false, false));
		m.set(MusicPlayer.SHOW, MusicPlayer.SHOW_WHILE_PLAYING);
		assertFalse(MusicPlayer.shown(m, true, false));
		assertTrue(MusicPlayer.shown(m, true, true));
		assertFalse(MusicPlayer.shown(m, false, false));
	}

	@Test
	void olderHideSwitchesBecomeShow() {
		assertEquals(MusicPlayer.SHOW_WITH_SONG, read("{}").option(MusicPlayer.SHOW));
		assertEquals(MusicPlayer.SHOW_ALWAYS, read("{\"hideWhenIdle\": false}").option(MusicPlayer.SHOW));
		assertEquals(MusicPlayer.SHOW_WHILE_PLAYING, read("{\"hideWhenPaused\": true}").option(MusicPlayer.SHOW));
		assertEquals(MusicPlayer.SHOW_WHILE_PLAYING, read("{\"hideWhenIdle\": false, \"hideWhenPaused\": true}").option(MusicPlayer.SHOW),
			"hiding while paused was the explicit choice");
		assertEquals(MusicPlayer.SHOW_WITH_SONG, read("{\"hideWhenIdle\": true, \"hideWhenPaused\": false}").option(MusicPlayer.SHOW));
		assertEquals(MusicPlayer.SHOW_ALWAYS, read("{\"show\": \"always\", \"hideWhenPaused\": true}").option(MusicPlayer.SHOW),
			"a file that already has Show keeps it");
	}

	@Test
	void olderColorsBecomeAccentAndTextWithTheirColoursKept() {
		ModuleState custom = read("{\"colors\": \"custom\", \"songNameColor\": \"#112233\", \"artistNameColor\": \"#445566\","
			+ " \"durationColor\": \"#778899\", \"progressBarColor\": \"#AABBCC\"}");
		assertEquals(MusicPlayer.ACCENT_CUSTOM, custom.option(MusicPlayer.ACCENT));
		assertEquals(MusicPlayer.TEXT_CUSTOM, custom.option(MusicPlayer.TEXT));
		assertEquals(0x112233, custom.rgb(MusicPlayer.TITLE_COLOR));
		assertEquals(0x445566, custom.rgb(MusicPlayer.ARTIST_COLOR));
		assertEquals(0x778899, custom.rgb(MusicPlayer.TIME_COLOR));
		assertEquals(0xAABBCC, custom.rgb(MusicPlayer.PROGRESS_COLOR));
		ModuleState art = read("{\"colors\": \"art\"}");
		assertEquals(MusicPlayer.ACCENT_ART, art.option(MusicPlayer.ACCENT));
		assertEquals(MusicPlayer.TEXT_STYLE, art.option(MusicPlayer.TEXT));
		ModuleState style = read("{\"colors\": \"style\"}");
		assertEquals(MusicPlayer.ACCENT_STYLE, style.option(MusicPlayer.ACCENT));
		assertEquals(MusicPlayer.TEXT_STYLE, style.option(MusicPlayer.TEXT));
		ModuleState newer = read("{\"colors\": \"custom\", \"accent\": \"art\"}");
		assertEquals(MusicPlayer.ACCENT_ART, newer.option(MusicPlayer.ACCENT), "a file that already has Accent keeps it");
		assertEquals(MusicPlayer.TEXT_STYLE, newer.option(MusicPlayer.TEXT));
	}

	@Test
	void rowsThatWaitForAnotherSettingSayWhy() {
		ModuleState m = fresh();
		assertEquals("Pick a swatch or Custom", ModuleSettings.inactiveReason(m, MusicPlayer.PROGRESS_COLOR));
		m.set(MusicPlayer.ACCENT, MusicPlayer.ACCENT_ART);
		assertEquals("Pick a swatch or Custom", ModuleSettings.inactiveReason(m, MusicPlayer.PROGRESS_COLOR), "the art picks the colour");
		m.set(MusicPlayer.ACCENT, MusicPlayer.ACCENT_CUSTOM);
		assertNull(ModuleSettings.inactiveReason(m, MusicPlayer.PROGRESS_COLOR));
		assertEquals("Only with Custom text", ModuleSettings.inactiveReason(m, MusicPlayer.TITLE_COLOR), "accent and text are apart");
		m.set(MusicPlayer.TEXT, MusicPlayer.TEXT_CUSTOM);
		assertNull(ModuleSettings.inactiveReason(m, MusicPlayer.TITLE_COLOR));
		m.set(MusicPlayer.TIMES, false);
		assertEquals("Turn on Song time first", ModuleSettings.inactiveReason(m, MusicPlayer.TIME_COLOR));
		assertEquals("Set Skip ahead or Skip back first", ModuleSettings.inactiveReason(m, MusicPlayer.SEEK_STEP));
		m.set(MusicPlayer.FORWARD_KEY, "key.keyboard.right.bracket");
		assertNull(ModuleSettings.inactiveReason(m, MusicPlayer.SEEK_STEP));
		m.set(MusicPlayer.ALBUM_ART, false);
		assertEquals("Turn on Album art first", ModuleSettings.inactiveReason(m, MusicPlayer.ART_SIZE));
		m.set(MusicPlayer.PROGRESS, false);
		assertEquals("Turn on Progress bar first", ModuleSettings.inactiveReason(m, MusicPlayer.BAR_THICKNESS));
		m.set(MusicPlayer.MOTION, MusicPlayer.MOTION_OFF);
		assertEquals("Animation is Off: long titles end in …", ModuleSettings.inactiveReason(m, MusicPlayer.SCROLL));
		m.set(MusicPlayer.SHOW, MusicPlayer.SHOW_WHILE_PLAYING);
		assertEquals("Hidden while paused", ModuleSettings.inactiveReason(m, MusicPlayer.DIM_PAUSED));
		assertNull(ModuleSettings.inactiveReason(m, MusicPlayer.CORNER_RADIUS));
	}

	@Test
	void themeDefaultsToTheFlintCardAndIsSavedByName() {
		ModuleState m = fresh();
		assertEquals(MusicPlayer.THEME_CARD, m.option(MusicPlayer.THEME), "older files and new users keep today's card");
		assertFalse(MusicPlayer.island(m));
		assertEquals(MusicPlayer.THEME_CARD, read("{\"colors\": \"art\", \"width\": 180}").option(MusicPlayer.THEME), "an older file keeps the card");
		assertEquals(180, read("{\"colors\": \"art\", \"width\": 180}").integer(MusicPlayer.WIDTH));
		String[] keys = {"card", "island", "liquid", "tinted", "graphite"};
		for (int i = 0; i < keys.length; i++) {
			assertEquals(keys[i], MusicPlayer.THEME.toJson(i).getAsString());
			assertEquals(i, read("{\"theme\": \"" + keys[i] + "\"}").option(MusicPlayer.THEME), keys[i] + " reads back");
		}
		assertEquals(MusicPlayer.THEME_CARD, read("{\"theme\": \"nonsense\"}").option(MusicPlayer.THEME), "an unknown theme falls back to the card");
		assertEquals(MusicPlayer.ISLAND_OPEN, m.option(MusicPlayer.ISLAND), "the full player");
		assertEquals(MusicPlayer.ISLAND_OPEN, read("{\"theme\": \"liquid\", \"islandSize\": \"auto\"}").option(MusicPlayer.ISLAND),
			"a round-11 file on the old Auto default starts on Open");
		assertEquals(MusicPlayer.ISLAND_AUTO, read("{\"islandView\": \"auto\"}").option(MusicPlayer.ISLAND));
		assertTrue(ModuleMigrations.retiredKeys(m.descriptor()).contains("islandSize"));
		assertEquals(4, m.integer(MusicPlayer.OPEN_FOR));
		assertTrue(m.bool(MusicPlayer.EQUALIZER));
	}

	@Test
	void islandRowsWaitForAnIslandTheme() {
		ModuleState m = fresh();
		assertEquals("Only with an island theme", ModuleSettings.inactiveReason(m, MusicPlayer.ISLAND));
		assertEquals("Only with an island theme", ModuleSettings.inactiveReason(m, MusicPlayer.EQUALIZER));
		assertEquals("Only with an island theme", ModuleSettings.inactiveReason(m, MusicPlayer.OPEN_FOR));
		assertNull(ModuleSettings.inactiveReason(m, MusicPlayer.WIDTH));
		m.set(MusicPlayer.THEME, MusicPlayer.THEME_LIQUID_GLASS);
		assertTrue(MusicPlayer.island(m));
		assertNull(ModuleSettings.inactiveReason(m, MusicPlayer.ISLAND));
		assertNull(ModuleSettings.inactiveReason(m, MusicPlayer.EQUALIZER));
		assertEquals("Only with Island Auto", ModuleSettings.inactiveReason(m, MusicPlayer.OPEN_FOR), "Open is the default");
		m.set(MusicPlayer.ISLAND, MusicPlayer.ISLAND_AUTO);
		assertNull(ModuleSettings.inactiveReason(m, MusicPlayer.OPEN_FOR));
		for (SettingDescriptor<?> full : new SettingDescriptor<?>[] {MusicPlayer.ARTIST, MusicPlayer.BUTTONS, MusicPlayer.TIMES, MusicPlayer.PROGRESS}) {
			assertEquals("The island theme sets this", ModuleSettings.inactiveReason(m, full), "the island always shows the whole player");
		}
		assertEquals("The island theme sets this", ModuleSettings.inactiveReason(m, MusicPlayer.WIDTH));
		assertEquals("The island theme sets this", ModuleSettings.inactiveReason(m, MusicPlayer.CORNER_RADIUS));
		m.set(MusicPlayer.ISLAND, MusicPlayer.ISLAND_TINY);
		assertEquals("Only with Island Auto", ModuleSettings.inactiveReason(m, MusicPlayer.OPEN_FOR));
	}
}

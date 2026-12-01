package com.flintclient.client.control.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.feature.clips.ClipSettings;
import com.flintclient.client.control.feature.clips.Clips;
import com.flintclient.client.control.model.mods.ClipMods.Recap;
import com.flintclient.client.control.store.LayoutCodec;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

/**
 * Recap's card: its defaults match the engine's, every choice reaches the engine, and the settings survive a save and a read.
 * Only in a release built with Recap ({@link com.flintclient.client.FlintFeatures#RECAP}); without it, {@code RecapOffTest}.
 */
class RecapSettingsTest {
	@org.junit.jupiter.api.BeforeEach
	void onlyWithRecap() {
		org.junit.jupiter.api.Assumptions.assumeTrue(com.flintclient.client.FlintFeatures.RECAP, "this release is built without Recap");
	}

	private static ModuleState recap(Layout layout) {
		return layout.module(ModuleRegistry.get(Recap.ID));
	}

	@Test
	void theCardIsTheEnginesModule() {
		assertEquals(Clips.MOD_ID, Recap.ID);
		assertEquals("Recap", ModuleRegistry.get(Recap.ID).name());
		assertEquals("key.keyboard.f8", Recap.SAVE_KEY.defaultValue());
	}

	@Test
	void defaultsAreTheEnginesDefaults() {
		ClipSettings s = Recap.settings(recap(new Layout("x", "X")));
		ClipSettings d = ClipSettings.defaults();
		assertEquals(d.lengthSeconds(), s.lengthSeconds());
		assertEquals(d.resolution(), s.resolution());
		assertEquals(d.fps(), s.fps());
		assertEquals(d.quality(), s.quality());
		assertEquals(d.encoder(), s.encoder());
		assertEquals(d.audio(), s.audio());
		assertEquals(d.audioVolume(), s.audioVolume());
		assertEquals("", s.exportPath());
	}

	@Test
	void everyChoiceReachesTheEngine() {
		ModuleState m = recap(new Layout("x", "X"));
		m.setEnabled(true);
		m.set(Recap.LENGTH, 120);
		m.set(Recap.RESOLUTION, 3);
		m.set(Recap.FPS, 2);
		m.set(Recap.QUALITY, 3);
		m.set(Recap.ENCODER, 1);
		m.set(Recap.GAME_AUDIO, false);
		m.set(Recap.AUDIO_VOLUME, 40);
		m.set(Recap.EXPORT_PATH, "D:\\Clips");
		ClipSettings s = Recap.settings(m);
		assertTrue(s.enabled());
		assertEquals(120, s.lengthSeconds());
		assertEquals(ClipSettings.Resolution.P2160, s.resolution());
		assertEquals(120, s.fps());
		assertEquals(ClipSettings.Quality.ULTRA, s.quality());
		assertEquals(ClipSettings.EncoderChoice.NVIDIA, s.encoder());
		assertFalse(s.audio());
		assertEquals(40, s.audioVolume());
		assertEquals("D:\\Clips", s.exportPath());
		m.set(Recap.RESOLUTION, 4);
		assertEquals(ClipSettings.Resolution.NATIVE, Recap.settings(m).resolution());
	}

	@Test
	void lengthStaysBetweenTenSecondsAndTwoMinutes() {
		assertEquals(10, Recap.LENGTH.min());
		assertEquals(120, Recap.LENGTH.max());
		assertEquals(30, Recap.LENGTH.defaultValue());
	}

	@Test
	void soundVolumeWaitsForGameSound() {
		ModuleState m = recap(new Layout("x", "X"));
		assertNull(Recap.inactiveReason(m, Recap.AUDIO_VOLUME));
		m.set(Recap.GAME_AUDIO, false);
		assertEquals("Turn on Game sound first", ModuleSettings.inactiveReason(m, Recap.AUDIO_VOLUME));
	}

	@Test
	void settingsSurviveASaveAndARead() {
		Layout layout = new Layout("x", "X");
		ModuleState m = recap(layout);
		m.setEnabled(true);
		m.set(Recap.SAVE_KEY, "key.keyboard.f9");
		m.set(Recap.LENGTH, 45);
		m.set(Recap.QUALITY, 0);
		m.set(Recap.SAVED_NOTICE, false);
		m.set(Recap.EXPORT_PATH, "C:\\Users\\You\\Videos\\Recap");
		JsonObject json = LayoutCodec.toJson(layout);
		Layout readLayout = LayoutCodec.read(json, "x");
		ModuleState read = recap(readLayout);
		assertTrue(read.enabled());
		assertEquals("key.keyboard.f9", read.text(Recap.SAVE_KEY));
		assertEquals(45, read.integer(Recap.LENGTH));
		assertEquals(0, read.option(Recap.QUALITY));
		assertFalse(read.bool(Recap.SAVED_NOTICE));
		assertEquals("C:\\Users\\You\\Videos\\Recap", read.text(Recap.EXPORT_PATH));
		// The revert arrow: back to empty (Recap's own folder), and that is what is saved next.
		assertTrue(read.resetSetting(Recap.EXPORT_PATH));
		assertTrue(read.isDefault(Recap.EXPORT_PATH));
		assertEquals("", recap(LayoutCodec.read(LayoutCodec.toJson(readLayout), "x")).text(Recap.EXPORT_PATH));
	}

	@Test
	void sizeEstimateFollowsQualityAndLength() {
		ModuleState m = recap(new Layout("x", "X"));
		long high = Recap.estimateBytes(m, 1920, 1080);
		// 1080p60 High: 0.12 bit a pixel, about 14.9 Mb/s, plus sound, for 30 s: about 56 MB.
		assertTrue(high > 50_000_000L && high < 62_000_000L, Long.toString(high));
		m.set(Recap.LENGTH, 60);
		assertEquals(2.0, Recap.estimateBytes(m, 1920, 1080) / (double) high, 0.01);
	}
}

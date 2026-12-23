package com.flintclient.client.control.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Performance › Preset: a picked preset reads back as picked on every line, any other mix as Custom. */
class PerformancePresetTest {
	/** Minecraft's options as a map, starting at its defaults. */
	private static Map<SettingDescriptor<?>, Object> defaults() {
		Map<SettingDescriptor<?>, Object> options = new HashMap<>();
		for (SettingDescriptor<?> option : VideoOptions.ALL) {
			options.put(option, option.defaultValue());
		}
		return options;
	}

	@Test
	void balancedIsMinecraftsDefaults() {
		Map<SettingDescriptor<?>, Object> options = defaults();
		assertEquals(PerformancePreset.BALANCED, PerformancePreset.match(o -> true, options::get, (o, v) -> v));
		assertEquals(PerformancePreset.BALANCED, VideoOptions.PRESET.defaultValue());
		assertEquals("Custom", VideoOptions.PRESET.labels().get(PerformancePreset.CUSTOM));
	}

	@Test
	void aPickedPresetReadsAsPickedUntilOneOptionChanges() {
		for (int preset = PerformancePreset.MAX_FPS; preset <= PerformancePreset.QUALITY; preset++) {
			Map<SettingDescriptor<?>, Object> options = defaults();
			assertTrue(PerformancePreset.apply(preset, o -> true, options::put));
			assertEquals(preset, PerformancePreset.match(o -> true, options::get, (o, v) -> v));
			options.put(VideoOptions.RENDER_DISTANCE, 31);
			assertEquals(PerformancePreset.CUSTOM, PerformancePreset.match(o -> true, options::get, (o, v) -> v));
		}
		assertFalse(PerformancePreset.apply(PerformancePreset.CUSTOM, o -> true, (o, v) -> { }), "Custom isn't picked");
		Map<SettingDescriptor<?>, Object> maxFps = defaults();
		PerformancePreset.apply(PerformancePreset.MAX_FPS, o -> true, maxFps::put);
		assertEquals(0, maxFps.get(VideoOptions.GRAPHICS), "Fast");
		assertEquals(false, maxFps.get(VideoOptions.ENTITY_SHADOWS));
		assertEquals(8, maxFps.get(VideoOptions.RENDER_DISTANCE));
	}

	@Test
	void aLineAppliesAndReadsOnlyTheOptionsItHas() {
		// 1.8.9: no simulation or entity distance, no biome blend; they're neither set nor read.
		Set<SettingDescriptor<?>> missing = Set.of(VideoOptions.SIMULATION_DISTANCE, VideoOptions.ENTITY_DISTANCE, VideoOptions.BIOME_BLEND);
		Map<SettingDescriptor<?>, Object> options = defaults();
		PerformancePreset.apply(PerformancePreset.QUALITY, o -> !missing.contains(o), options::put);
		assertEquals(VideoOptions.BIOME_BLEND.defaultValue(), options.get(VideoOptions.BIOME_BLEND));
		assertEquals(PerformancePreset.QUALITY, PerformancePreset.match(o -> !missing.contains(o), options::get, (o, v) -> v));
	}

	@Test
	void aDistanceThisMemoryCantHoldStillReadsAsThePreset() {
		// Less than a gigabyte for Java: render distance stops at 16 (Quality's own value); a fit keeps a preset readable.
		Map<SettingDescriptor<?>, Object> options = defaults();
		PerformancePreset.apply(PerformancePreset.QUALITY, o -> true, (o, v) -> options.put(o, o == VideoOptions.RENDER_DISTANCE ? Math.min(10, (Integer) v) : v));
		assertEquals(PerformancePreset.QUALITY, PerformancePreset.match(o -> true, options::get,
			(o, v) -> o == VideoOptions.RENDER_DISTANCE ? Math.min(10, (Integer) v) : v));
	}
}

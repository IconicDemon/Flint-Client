package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.SoundMixer;
import com.flintclient.client.control.model.mods.UtilityMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import java.util.HashMap;
import java.util.Map;

/**
 * Better Sounds on 1.8.9, the shared module's backend, as on every line (26.x's {@code Mc263Sounds}): every sound's volume times
 * its category's percentage and its own (Single sounds, any 1.8.9 sound id from the picker), on your side only; Minecraft's own
 * volume sliders still apply. 1.8.9 names its sounds differently ({@code mob.zombie.say}, {@code dig.stone}), so each is put in
 * the category newer Minecraft gives the same sound ({@link #category}). Factors are cached per sound id and dropped when the
 * settings (or the profile) change, so a sound costs one map read. SoundEngineMixin multiplies the engine's volume.
 */
public final class BetterSounds extends Module {
	private final Setting.Int[] categories = new Setting.Int[UtilityMods.BetterSounds.CATEGORY.length];
	private final int[] percent = new int[UtilityMods.BetterSounds.CATEGORY.length];
	private final Map<String, Float> cache = new HashMap<String, Float>();
	private Object cachedFor;
	private int cachedRevision = -1;

	public BetterSounds() {
		super(UtilityMods.BetterSounds.ID, "better_sounds");
		for (int i = 0; i < categories.length; i++) {
			categories[i] = integer(UtilityMods.BetterSounds.CATEGORY[i]);
		}
		reads(UtilityMods.BetterSounds.PER_SOUND);
	}

	/** The factor (0 to 1) for sound {@code id} ({@code minecraft:mob.zombie.say}); 1 while Better Sounds is off. */
	public float factor(String id) {
		if (!enabled() || id == null) {
			return 1;
		}
		com.flintclient.client.control.model.ModuleState state = state();
		if (state != cachedFor || state.revision() != cachedRevision) {
			cachedFor = state;
			cachedRevision = state.revision();
			cache.clear();
			for (int i = 0; i < percent.length; i++) {
				percent[i] = categories[i].value();
			}
		}
		Float cached = cache.get(id);
		if (cached == null) {
			int colon = id.indexOf(':');
			String path = colon < 0 ? id : id.substring(colon + 1);
			float k = percent[category(path)] / 100F;
			Integer own = state.values(UtilityMods.BetterSounds.PER_SOUND).get(id);
			if (own != null) {
				k *= own / 100F;
			}
			cached = Math.max(0, Math.min(1, k));
			cache.put(id, cached);
		}
		return cached;
	}

	/**
	 * The {@link SoundMixer#CATEGORIES} index (or {@link SoundMixer#OTHER}) of 1.8.9 sound path {@code path}: the category newer
	 * Minecraft gives the same sound (mob.* and game.* are entity sounds, dig.* and step.* block sounds, records.* music discs...).
	 */
	public static int category(String path) {
		int modern = SoundMixer.category(path);
		if (modern != SoundMixer.OTHER) {
			// item.*, ambient.*, music.*: the same head as newer Minecraft (but rain and thunder are weather).
			if (path.startsWith("ambient.weather.")) {
				return index("weather");
			}
			return modern;
		}
		int dot = path.indexOf('.');
		String head = dot < 0 ? path : path.substring(0, dot);
		switch (head) {
			case "mob":
			case "game":
			case "damage":
			case "fireworks":
			case "creeper":
			case "minecart":
				return index("entity");
			case "dig":
			case "step":
			case "tile":
			case "liquid":
			case "fire":
			case "note":
			case "portal":
				return index("block");
			case "records":
				return index("music_disc");
			case "gui":
				return index("ui");
			case "random":
				return random(path.substring(dot + 1));
			default:
				return SoundMixer.OTHER;
		}
	}

	private static int random(String rest) {
		switch (rest) {
			case "pop":
			case "eat":
			case "drink":
			case "burp":
			case "bow":
			case "bowhit":
			case "break":
				return index("item");
			case "chestopen":
			case "chestclosed":
			case "door_open":
			case "door_close":
			case "anvil_break":
			case "anvil_land":
			case "anvil_use":
			case "click":
			case "fizz":
			case "wood_click":
				return index("block");
			default:
				return index("entity");
		}
	}

	private static int index(String category) {
		for (int i = 0; i < SoundMixer.CATEGORIES.length; i++) {
			if (SoundMixer.CATEGORIES[i].equals(category)) {
				return i;
			}
		}
		return SoundMixer.OTHER;
	}
}

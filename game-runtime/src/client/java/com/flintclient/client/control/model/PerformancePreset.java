package com.flintclient.client.control.model;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;

/**
 * Performance › Preset ({@link VideoOptions#PRESET}): Max FPS, Balanced or Quality sets the Minecraft options that cost the most
 * frames together; any other mix reads as Custom. Balanced is Minecraft's own defaults. Each line applies only the options it
 * has (1.8.9 has no simulation or entity distance, no biome blend), and the preset is read back from the same ones, so a
 * preset picked there reads as picked. Pure logic: the platform's {@code MinecraftOptions} reads and writes the options.
 */
public final class PerformancePreset {
	public static final int MAX_FPS = 0;
	public static final int BALANCED = 1;
	public static final int QUALITY = 2;
	/** Not a preset to pick: what any other mix reads as. */
	public static final int CUSTOM = 3;

	/** Each preset's values, in menu units, in the order they are applied. */
	static final List<Map<SettingDescriptor<?>, Object>> VALUES = List.of(
		values(8, 6, 75, 0, 0, 1, false, 0),
		values(12, 12, 100, 1, 2, 0, true, 2),
		values(16, 12, 125, 1, 2, 0, true, 3));

	private PerformancePreset() {
	}

	private static Map<SettingDescriptor<?>, Object> values(int render, int simulation, int entities, int graphics, int clouds, int particles,
		boolean shadows, int biomeBlend) {
		Map<SettingDescriptor<?>, Object> v = new LinkedHashMap<>();
		// Graphics first: on the versions where its preset sets quality options itself, the ones below then win.
		v.put(VideoOptions.GRAPHICS, graphics);
		v.put(VideoOptions.RENDER_DISTANCE, render);
		v.put(VideoOptions.SIMULATION_DISTANCE, simulation);
		v.put(VideoOptions.ENTITY_DISTANCE, entities);
		v.put(VideoOptions.CLOUDS, clouds);
		v.put(VideoOptions.PARTICLES, particles);
		v.put(VideoOptions.ENTITY_SHADOWS, shadows);
		v.put(VideoOptions.BIOME_BLEND, biomeBlend);
		return java.util.Collections.unmodifiableMap(v);
	}

	/** The options a preset sets, in the order it sets them. */
	public static List<SettingDescriptor<?>> options() {
		return List.copyOf(VALUES.get(BALANCED).keySet());
	}

	/** {@code preset}'s value of {@code option}, or null when the preset doesn't set it. */
	public static @Nullable Object value(int preset, SettingDescriptor<?> option) {
		return VALUES.get(preset).get(option);
	}

	/**
	 * Which preset the options make now ({@link #CUSTOM} when none): {@code has} says which options this line sets,
	 * {@code get} reads one, {@code fit} turns a preset's value into what the option can hold here (a render distance above
	 * what this Java's memory allows reads as the largest allowed).
	 */
	public static int match(Predicate<SettingDescriptor<?>> has, Function<SettingDescriptor<?>, Object> get,
		BiFunction<SettingDescriptor<?>, Object, Object> fit) {
		for (int preset = MAX_FPS; preset <= QUALITY; preset++) {
			boolean all = true;
			boolean any = false;
			for (Map.Entry<SettingDescriptor<?>, Object> e : VALUES.get(preset).entrySet()) {
				if (!has.test(e.getKey())) {
					continue;
				}
				any = true;
				if (!fit.apply(e.getKey(), e.getValue()).equals(get.apply(e.getKey()))) {
					all = false;
					break;
				}
			}
			if (all && any) {
				return preset;
			}
		}
		return CUSTOM;
	}

	/** Sets {@code preset}'s values through {@code set} (the options {@code has} names); whether {@code preset} is one to pick. */
	public static boolean apply(int preset, Predicate<SettingDescriptor<?>> has, java.util.function.BiConsumer<SettingDescriptor<?>, Object> set) {
		if (preset < MAX_FPS || preset > QUALITY) {
			return false;
		}
		for (Map.Entry<SettingDescriptor<?>, Object> e : VALUES.get(preset).entrySet()) {
			if (has.test(e.getKey())) {
				set.accept(e.getKey(), e.getValue());
			}
		}
		return true;
	}
}

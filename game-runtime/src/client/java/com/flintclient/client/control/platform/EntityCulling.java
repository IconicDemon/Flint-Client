package com.flintclient.client.control.platform;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.model.SettingDescriptor;
import com.flintclient.client.control.model.VideoOptions;
import java.lang.reflect.Field;
import org.jspecify.annotations.Nullable;

/**
 * The bundled Entity Culling mod (Flint's performance set, every Fabric line) as Performance › Entities shows it: it skips
 * drawing (and ticking) the mobs, players, chests and signs you can't see, but its settings screen needs Mod Menu, which
 * Flint doesn't ship, so nobody could see it was there or turn it off when something seemed to vanish. Its four main switches
 * are its live config's own fields ({@code EntityCullingModBase.instance.config}: skipEntityCulling, skipBlockEntityCulling,
 * tickCulling, renderNametagsThroughWalls), which it reads every frame or tick, so a change applies at once; written to
 * {@code config/entityculling.json} when the menu closes ({@code writeConfig}, as its own screen saves). Reflection (Flint
 * doesn't compile against it); the same names in 1.6.1 (1.19.2) and 1.12.3 (26.4). Anything unexpected: it counts as not there.
 */
public final class EntityCulling {
	/** 0: not looked yet; 1: there and bound; -1: not there (or its config changed). */
	private static int known;
	private static boolean dirty;
	private static @Nullable Object mod;
	private static @Nullable Object config;

	private EntityCulling() {
	}

	/** Whether Entity Culling runs and Flint can reach its settings (looked up once it has started). */
	public static boolean loaded() {
		if (known == 0) {
			known = bind();
		}
		return known > 0;
	}

	/** Whether {@code option} is one of Entity Culling's switches. */
	public static boolean owns(SettingDescriptor<?> option) {
		return field(option) != null;
	}

	/** The config field behind {@code option}, or null. */
	private static @Nullable String field(SettingDescriptor<?> option) {
		if (option == VideoOptions.CULL_ENTITIES) {
			return "skipEntityCulling";
		}
		if (option == VideoOptions.CULL_BLOCK_ENTITIES) {
			return "skipBlockEntityCulling";
		}
		if (option == VideoOptions.TICK_CULLING) {
			return "tickCulling";
		}
		if (option == VideoOptions.NAMETAGS_THROUGH_WALLS) {
			return "renderNametagsThroughWalls";
		}
		return null;
	}

	/** Whether the field says the opposite of the row (skip… is "Hide … behind walls" off). */
	private static boolean inverted(SettingDescriptor<?> option) {
		return option == VideoOptions.CULL_ENTITIES || option == VideoOptions.CULL_BLOCK_ENTITIES;
	}

	/** 1: bound; -1: not there or its config changed; 0: installed but not started yet (looked up again next time). */
	private static int bind() {
		try {
			if (!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("entityculling")) {
				return -1;
			}
			Class<?> base = Class.forName("dev.tr7zw.entityculling.EntityCullingModBase", true, EntityCulling.class.getClassLoader());
			mod = base.getField("instance").get(null);
			if (mod == null) {
				return 0;
			}
			config = mod.getClass().getField("config").get(mod);
			for (SettingDescriptor<?> option : new SettingDescriptor<?>[] {VideoOptions.CULL_ENTITIES, VideoOptions.CULL_BLOCK_ENTITIES,
				VideoOptions.TICK_CULLING, VideoOptions.NAMETAGS_THROUGH_WALLS}) {
				config.getClass().getField(field(option)).getBoolean(config);
			}
			mod.getClass().getMethod("writeConfig");
			FlintLog.LOGGER.info("Flint: Entity Culling found; Performance › Entities sets it");
			return 1;
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			FlintLog.LOGGER.warn("Flint: Entity Culling's settings can't be reached ({})", e.toString());
			return -1;
		}
	}

	/** {@code option}'s value (its default when Entity Culling can't be read). */
	public static Object get(SettingDescriptor<?> option) {
		String name = field(option);
		if (name == null || !loaded()) {
			return option.defaultValue();
		}
		try {
			boolean value = config.getClass().getField(name).getBoolean(config);
			return inverted(option) != value;
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			fail(e);
			return option.defaultValue();
		}
	}

	/** Sets {@code option} in Entity Culling's live config (it applies at once); whether it changed. */
	public static boolean set(SettingDescriptor<?> option, Object value) {
		String name = field(option);
		if (name == null || !loaded() || value.equals(get(option))) {
			return false;
		}
		try {
			config.getClass().getField(name).setBoolean(config, inverted(option) != (Boolean) value);
			dirty = true;
			return true;
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			fail(e);
			return false;
		}
	}

	/** The menu closed: what changed is written to {@code config/entityculling.json}. */
	public static void menuClosed() {
		if (!dirty || known <= 0) {
			return;
		}
		dirty = false;
		try {
			mod.getClass().getMethod("writeConfig").invoke(mod);
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			fail(e);
		}
	}

	private static void fail(Throwable e) {
		FlintLog.LOGGER.warn("Flint: Entity Culling's settings stopped answering ({})", e.toString());
		known = -1;
	}
}

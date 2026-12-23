package com.flintclient.client.control.platform;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.model.BackgroundLimits;
import com.flintclient.client.control.model.SettingDescriptor;
import com.flintclient.client.control.model.VideoOptions;
import java.lang.reflect.Method;
import net.minecraft.sounds.SoundSource;
import org.jspecify.annotations.Nullable;

/**
 * The bundled Dynamic FPS mod (Flint's performance set, every Fabric line) as Performance › In the background shows it. It is
 * what lowers the frame rate and the sound while Minecraft is unfocused, minimized or idle, but its own settings screen needs
 * Mod Menu and Cloth Config, which Flint doesn't ship, so nobody could change it. Here its settings are Flint's rows: read
 * from and written to its live config ({@code DynamicFPSConfig.INSTANCE}, the same setters its own screen calls, then
 * {@code DynamicFPSMod.onConfigChanged}), saved to {@code config/dynamic_fps.json} when the menu closes. Flint's own
 * background limiter steps aside while it runs ({@code Mc263GameOptions.framerateLimit}), so one set of rows owns the
 * background. Reflection (Flint doesn't compile against it); the same API in 3.11.4 (1.19) and 3.11.11 (26.4). Anything
 * unexpected: it counts as not there, and Flint's own limiter and rows take over.
 */
public final class DynamicFps {
	/** 0: not looked yet; 1: there and bound; -1: not there (or its API changed). */
	private static int known;
	private static boolean dirty;
	private static @Nullable Object config;
	private static @Nullable Object unfocused;
	private static @Nullable Object invisible;
	private static @Nullable Object abandoned;
	private static @Nullable Method get;
	private static @Nullable Method save;
	private static @Nullable Method idle;
	private static @Nullable Method timeout;
	private static @Nullable Method setTimeout;
	private static @Nullable Method uncapMenu;
	private static @Nullable Method setUncapMenu;
	private static @Nullable Method target;
	private static @Nullable Method setTarget;
	private static @Nullable Method volume;
	private static @Nullable Method setVolume;
	private static @Nullable Method changed;

	private DynamicFps() {
	}

	/** Whether Dynamic FPS runs and Flint can reach its settings (looked up once). */
	public static boolean loaded() {
		if (known == 0) {
			known = bind() ? 1 : -1;
		}
		return known > 0;
	}

	/** Whether {@code option} is one of the rows Dynamic FPS keeps. */
	public static boolean owns(SettingDescriptor<?> option) {
		return option == VideoOptions.UNFOCUSED_FPS || option == VideoOptions.UNFOCUSED_VOLUME || option == VideoOptions.MINIMIZED_PAUSED
			|| option == VideoOptions.IDLE_AFTER || option == VideoOptions.IDLE_FPS || option == VideoOptions.MENU_FPS;
	}

	private static boolean bind() {
		try {
			if (!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("dynamic_fps")) {
				return false;
			}
			ClassLoader loader = DynamicFps.class.getClassLoader();
			Class<?> configClass = Class.forName("dynamic_fps.impl.config.DynamicFPSConfig", true, loader);
			Class<?> stateClass = Class.forName("dynamic_fps.impl.PowerState", true, loader);
			config = configClass.getField("INSTANCE").get(null);
			get = configClass.getMethod("get", stateClass);
			save = configClass.getMethod("save");
			idle = configClass.getMethod("idle");
			uncapMenu = configClass.getMethod("uncapMenuFrameRate");
			setUncapMenu = configClass.getMethod("setUncapMenuFrameRate", boolean.class);
			Class<?> idleClass = idle.getReturnType();
			timeout = idleClass.getMethod("timeout");
			setTimeout = idleClass.getMethod("setTimeout", int.class);
			Class<?> stateConfig = get.getReturnType();
			target = stateConfig.getMethod("frameRateTarget");
			setTarget = stateConfig.getMethod("setFrameRateTarget", int.class);
			volume = stateConfig.getMethod("rawVolumeMultiplier", SoundSource.class);
			setVolume = stateConfig.getMethod("setVolumeMultiplier", SoundSource.class, float.class);
			changed = Class.forName("dynamic_fps.impl.DynamicFPSMod", true, loader).getMethod("onConfigChanged");
			unfocused = state(stateClass, "UNFOCUSED");
			invisible = state(stateClass, "INVISIBLE");
			abandoned = state(stateClass, "ABANDONED");
			// One read, so a broken API is found here and not on the menu's first frame.
			target.invoke(get.invoke(config, unfocused));
			FlintLog.LOGGER.info("Flint: Dynamic FPS found; Performance › In the background sets it");
			return true;
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			FlintLog.LOGGER.warn("Flint: Dynamic FPS's settings can't be reached ({}); Flint's own background limit is used", e.toString());
			return false;
		}
	}

	private static Object state(Class<?> stateClass, String name) throws ReflectiveOperationException {
		for (Object constant : stateClass.getEnumConstants()) {
			if (((Enum<?>) constant).name().equals(name)) {
				return constant;
			}
		}
		throw new NoSuchFieldException(name);
	}

	/** {@code option}'s value in the menu's units (its default when Dynamic FPS can't be read). */
	public static Object get(SettingDescriptor<?> option) {
		if (!loaded()) {
			return option.defaultValue();
		}
		try {
			if (option == VideoOptions.UNFOCUSED_FPS) {
				return BackgroundLimits.fpsStep(frameRate(unfocused), 0);
			}
			if (option == VideoOptions.UNFOCUSED_VOLUME) {
				float v = (Float) volume.invoke(get.invoke(config, unfocused), SoundSource.MASTER);
				return Math.max(0, Math.min(100, Math.round(v * 100)));
			}
			if (option == VideoOptions.MINIMIZED_PAUSED) {
				return frameRate(invisible) == 0;
			}
			if (option == VideoOptions.IDLE_AFTER) {
				return BackgroundLimits.idleStep((Integer) timeout.invoke(idle.invoke(config)));
			}
			if (option == VideoOptions.IDLE_FPS) {
				return BackgroundLimits.fpsStep(frameRate(abandoned), 1);
			}
			if (option == VideoOptions.MENU_FPS) {
				return (Boolean) uncapMenu.invoke(config) ? 1 : 0;
			}
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			fail(e);
		}
		return option.defaultValue();
	}

	/** Sets {@code option} (menu units) in Dynamic FPS, which applies it at once; whether it changed. */
	public static boolean set(SettingDescriptor<?> option, Object value) {
		if (!loaded() || value.equals(get(option))) {
			return false;
		}
		try {
			if (option == VideoOptions.UNFOCUSED_FPS) {
				setTarget.invoke(get.invoke(config, unfocused), BackgroundLimits.fpsTarget((Integer) value));
			} else if (option == VideoOptions.UNFOCUSED_VOLUME) {
				setVolume.invoke(get.invoke(config, unfocused), SoundSource.MASTER, Math.max(0, Math.min(100, (Integer) value)) / 100F);
			} else if (option == VideoOptions.MINIMIZED_PAUSED) {
				// Off: minimized like unfocused would be without a limit (Dynamic FPS's -1).
				setTarget.invoke(get.invoke(config, invisible), (Boolean) value ? 0 : -1);
			} else if (option == VideoOptions.IDLE_AFTER) {
				setTimeout.invoke(idle.invoke(config), BackgroundLimits.idleSeconds((Integer) value));
			} else if (option == VideoOptions.IDLE_FPS) {
				int step = (Integer) value;
				setTarget.invoke(get.invoke(config, abandoned), step >= BackgroundLimits.SAME_AS_GAME ? -1 : Math.max(1, step));
			} else if (option == VideoOptions.MENU_FPS) {
				setUncapMenu.invoke(config, (Integer) value == 1);
			} else {
				return false;
			}
			changed.invoke(null);
			dirty = true;
			return true;
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			fail(e);
			return false;
		}
	}

	/** The menu closed: what changed is written to {@code config/dynamic_fps.json}, as Dynamic FPS's own screen saves it. */
	public static void menuClosed() {
		if (!dirty || known <= 0) {
			return;
		}
		dirty = false;
		try {
			save.invoke(config);
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			fail(e);
		}
	}

	private static int frameRate(@Nullable Object state) throws ReflectiveOperationException {
		return (Integer) target.invoke(get.invoke(config, state));
	}

	private static void fail(Throwable e) {
		FlintLog.LOGGER.warn("Flint: Dynamic FPS's settings stopped answering ({}); Flint's own background limit is used", e.toString());
		known = -1;
	}
}

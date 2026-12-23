package com.flintclient.client.platform;


import com.flintclient.client.compat.McCompat;
import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.BackgroundLimits;
import com.flintclient.client.control.model.FullscreenChoice;
import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.control.model.PerformancePreset;
import com.flintclient.client.control.model.IntSetting;
import com.flintclient.client.control.model.OptionSetting;
import com.flintclient.client.control.model.SettingDescriptor;
import com.flintclient.client.control.model.VideoOptions;
import com.flintclient.client.control.platform.DynamicFps;
import com.flintclient.client.control.platform.EntityCulling;
import com.flintclient.client.control.platform.FullscreenSync;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import org.jspecify.annotations.Nullable;

/**
 * Minecraft's own video options for the Right Shift menu's Graphics tab ({@link VideoOptions}): read from and written to
 * Minecraft's {@link Options} itself, through each option's own setter, so Minecraft applies a change exactly as its Video
 * Settings do (the world redrawn, the window resized, the preset turned Custom). What needs a texture reload (mipmaps, and the
 * texture filtering a preset sets) is reloaded when the menu closes, as Minecraft's Video Settings screen does on close, and
 * {@code options.txt} is written then too. An option a Minecraft version lacks reads as unavailable and its row stays hidden.
 * Platform class (see {@link Clock}).
 */
public final class MinecraftOptions {
	/** Mipmaps and texture filtering as the menu opened (to reload textures on close only if they changed). */
	private static int texturesAtOpen = Integer.MIN_VALUE;
	private static boolean changed;

	private MinecraftOptions() {
	}

	private static @Nullable Options options() {
		return Minecraft.getInstance().options;
	}

	/** Minecraft's option behind {@code option}, or null when this version has none. */
	private static @Nullable OptionInstance<?> instance(Options o, SettingDescriptor<?> option) {
		return switch (option.id()) {
			case "fullscreen" -> o.fullscreen();
			case "enableVsync" -> o.enableVsync();
			case "maxFps" -> o.framerateLimit();
			case "guiScale" -> o.guiScale();
			case "fov" -> o.fov();
			case "gamma" -> o.gamma();
			case "bobView" -> o.bobView();
			case "graphics" -> McCompat.graphicsOption();
			case "renderDistance" -> o.renderDistance();
			case "simulationDistance" -> o.simulationDistance();
			case "entityDistanceScaling" -> o.entityDistanceScaling();
			case "ao" -> o.ambientOcclusion();
			case "renderClouds" -> o.cloudStatus();
			case "particles" -> o.particles();
			case "entityShadows" -> o.entityShadows();
			case "biomeBlendRadius" -> o.biomeBlendRadius();
			case "mipmapLevels" -> o.mipmapLevels();
			case "prioritizeChunkUpdates" -> o.prioritizeChunkUpdates();
			case "fovEffectScale" -> o.fovEffectScale();
			case "screenEffectScale" -> o.screenEffectScale();
			case "darknessEffectScale" -> o.darknessEffectScale();
			case "hideLightningFlash" -> o.hideLightningFlash();
			default -> null;
		};
	}

	/** Options Minecraft keeps as 0 to 1 that the menu shows as percentages. */
	private static final Set<SettingDescriptor<?>> PERCENT = Set.of(VideoOptions.BRIGHTNESS, VideoOptions.FOV_EFFECTS, VideoOptions.DISTORTION,
		VideoOptions.DARKNESS_PULSING);

	/** Whether this Minecraft has {@code option}. */
	public static boolean has(SettingDescriptor<?> option) {
		if (option == VideoOptions.FULLSCREEN_MODE || option == VideoOptions.PRESET) {
			return options() != null;
		}
		if (EntityCulling.owns(option)) {
			return EntityCulling.loaded();
		}
		if (DynamicFps.owns(option)) {
			// Unfocused FPS and Idle after are Flint's own limiter without Dynamic FPS; the rest only it does.
			return DynamicFps.loaded() || option == VideoOptions.UNFOCUSED_FPS || option == VideoOptions.IDLE_AFTER;
		}
		Options o = options();
		return o != null && instance(o, option) != null;
	}

	/** Performance › In the background without Dynamic FPS: Flint's own limiter's value (menu units). */
	private static Object flintBackground(SettingDescriptor<?> option) {
		var s = ControlState.settings();
		if (option == VideoOptions.UNFOCUSED_FPS) {
			return s.gameBool(GameOptions.LIMIT_UNFOCUSED) ? BackgroundLimits.fpsStep(s.gameInt(GameOptions.INACTIVE_FPS), 0) : BackgroundLimits.SAME_AS_GAME;
		}
		return s.gameBool(GameOptions.LIMIT_IDLE) ? BackgroundLimits.idleStep(s.gameInt(GameOptions.IDLE_MINUTES) * 60 + s.gameInt(GameOptions.IDLE_SECONDS)) : 0;
	}

	/** Sets Flint's own limiter from a background row (no Dynamic FPS). */
	private static void setFlintBackground(SettingDescriptor<?> option, int value) {
		var s = ControlState.settings();
		if (option == VideoOptions.UNFOCUSED_FPS) {
			int fps = BackgroundLimits.fpsTarget(value);
			s.setGame(GameOptions.LIMIT_UNFOCUSED, fps >= 0);
			if (fps >= 0) {
				s.setGame(GameOptions.INACTIVE_FPS, GameOptions.INACTIVE_FPS.coerce(fps));
			}
			return;
		}
		int seconds = BackgroundLimits.idleSeconds(value);
		s.setGame(GameOptions.LIMIT_IDLE, seconds > 0);
		if (seconds > 0) {
			s.setGame(GameOptions.IDLE_MINUTES, seconds / 60);
			s.setGame(GameOptions.IDLE_SECONDS, seconds % 60);
		}
	}

	/** {@code option}'s value now, in the menu's units (its default when Minecraft has no such option). */
	public static Object get(SettingDescriptor<?> option) {
		if (option == VideoOptions.FULLSCREEN_MODE) {
			Options o = options();
			return o == null ? option.defaultValue() : FullscreenChoice.of(o.fullscreen().get(), ControlState.settings().gameBool(GameOptions.BORDERLESS_FULLSCREEN));
		}
		if (EntityCulling.owns(option)) {
			return EntityCulling.get(option);
		}
		if (DynamicFps.owns(option)) {
			return DynamicFps.loaded() ? DynamicFps.get(option) : has(option) ? flintBackground(option) : option.defaultValue();
		}
		if (option == VideoOptions.PRESET) {
			return options() == null ? option.defaultValue() : PerformancePreset.match(MinecraftOptions::presetReads, MinecraftOptions::get, MinecraftOptions::fit);
		}
		Options o = options();
		OptionInstance<?> instance = o == null ? null : instance(o, option);
		if (instance == null) {
			return option.defaultValue();
		}
		Object value = instance.get();
		if (PERCENT.contains(option)) {
			return (int) Math.round(((Number) value).doubleValue() * 100);
		}
		if (option == VideoOptions.ENTITY_DISTANCE) {
			return (int) Math.round(((Number) value).doubleValue() * 4) * 25;
		}
		if (value instanceof Enum<?> e && option.defaultValue() instanceof Boolean) {
			return switchOf(e);
		}
		if (value instanceof Enum<?> e) {
			// Graphics: Custom (Minecraft's own Video Settings changed one of its options) shows as the menu's Custom.
			int at = e.ordinal();
			return option == VideoOptions.GRAPHICS && at > 3 ? -1 : at;
		}
		return value;
	}

	/**
	 * A menu switch over an option this Minecraft still keeps as a choice (1.19.x's Smooth Lighting: Off, Minimum, Maximum; 1.19.4
	 * made it On/Off): on unless it is the first choice (Off).
	 */
	static boolean switchOf(Enum<?> choice) {
		return choice.ordinal() != 0;
	}

	/** The choice a switch sets such an option to: the first (Off) or the last (Maximum, what On is on later versions). */
	static Object choiceOf(Object[] choices, boolean on) {
		return on ? choices[choices.length - 1] : choices[0];
	}

	/**
	 * Sets {@code option} to {@code value} (menu units) through Minecraft's own setter, which applies it; whether it changed.
	 * Fabulous is refused on a graphics driver Minecraft's warning list names (its own Video Settings ask first there).
	 */
	@SuppressWarnings("unchecked")
	public static boolean set(SettingDescriptor<?> option, Object value) {
		if (option == VideoOptions.FULLSCREEN_MODE) {
			return setFullscreenMode((Integer) value);
		}
		if (option == VideoOptions.PRESET) {
			int preset = (Integer) value;
			if (options() == null || value.equals(get(option)) || !PerformancePreset.apply(preset, MinecraftOptions::has, (o, v) -> set(o, fit(o, v)))) {
				return false;
			}
			changed = true;
			return true;
		}
		if (EntityCulling.owns(option)) {
			return EntityCulling.set(option, value);
		}
		if (DynamicFps.owns(option)) {
			if (DynamicFps.loaded()) {
				return DynamicFps.set(option, value);
			}
			if (!has(option) || value.equals(get(option))) {
				return false;
			}
			setFlintBackground(option, (Integer) value);
			return true;
		}
		Options o = options();
		OptionInstance<Object> instance = o == null ? null : (OptionInstance<Object>) instance(o, option);
		if (instance == null || value.equals(get(option))) {
			return false;
		}
		Object now = instance.get();
		Object next;
		if (PERCENT.contains(option)) {
			next = Math.clamp((Integer) value / 100.0, 0.0, 1.0);
		} else if (option == VideoOptions.ENTITY_DISTANCE) {
			next = Math.clamp((Integer) value / 100.0, 0.5, 5.0);
		} else if (now instanceof Enum<?> e && value instanceof Boolean on) {
			next = choiceOf(e.getDeclaringClass().getEnumConstants(), on);
		} else if (now instanceof Enum<?> e) {
			Object[] constants = e.getDeclaringClass().getEnumConstants();
			int index = (Integer) value;
			if (index < 0 || index >= constants.length) {
				return false;
			}
			if (option == VideoOptions.GRAPHICS && index > 2) {
				// Custom is what changing one quality option makes it, not a preset to pick.
				return false;
			}
			if (option == VideoOptions.GRAPHICS && index == 2 && Minecraft.getInstance().getGpuWarnlistManager().hasWarnings()) {
				return false;
			}
			next = constants[index];
		} else if (now instanceof Integer && option instanceof IntSetting number) {
			// Minecraft resets an option to its default on a value outside its range: kept inside it.
			next = Math.clamp((Integer) value, number.min(), max(number));
		} else {
			next = value;
		}
		instance.set(next);
		changed = true;
		return true;
	}

	/**
	 * The highest value Minecraft takes for {@code option} now: the render and simulation distances stop at 16 chunks with
	 * less than a gigabyte for Java (as Minecraft's own sliders), the GUI scale at the largest this window fits.
	 */
	public static int max(IntSetting option) {
		if (option == VideoOptions.RENDER_DISTANCE || option == VideoOptions.SIMULATION_DISTANCE) {
			return Runtime.getRuntime().maxMemory() >= 1_000_000_000L ? option.max() : Math.min(16, option.max());
		}
		if (option == VideoOptions.GUI_SCALE) {
			Minecraft mc = Minecraft.getInstance();
			return Math.clamp(mc.getWindow().calculateScale(0, mc.isEnforceUnicode()), 1, option.max());
		}
		return option.max();
	}

	/**
	 * How many of {@code option}'s choices this Minecraft has, from the first: every one, but Graphics' Custom only where
	 * Minecraft has it (1.21.11 and later).
	 */
	public static int choices(OptionSetting option) {
		if (option == VideoOptions.GRAPHICS) {
			try {
				Options o = options();
				OptionInstance<?> instance = o == null ? null : instance(o, option);
				if (instance != null && instance.get() instanceof Enum<?> e) {
					return Math.min(option.labels().size(), e.getDeclaringClass().getEnumConstants().length);
				}
			} catch (RuntimeException | LinkageError ignored) {
				// The three presets.
			}
			return Math.min(3, option.labels().size());
		}
		return option.labels().size();
	}

	/**
	 * Fullscreen mode: Windowed, Borderless or Exclusive ({@link FullscreenChoice}). Flint's Borderless switch is set first, and on
	 * 26.x Minecraft's Exclusive Fullscreen follows it at once ({@link FullscreenSync#now}), so the window is made the right kind
	 * the first time; already fullscreen, a change of kind is made by the same code as a change of Flint's switch.
	 */
	private static boolean setFullscreenMode(int choice) {
		Options o = options();
		if (o == null || choice < FullscreenChoice.WINDOWED || choice > FullscreenChoice.EXCLUSIVE || get(VideoOptions.FULLSCREEN_MODE).equals(choice)) {
			return false;
		}
		var s = ControlState.settings();
		boolean borderless = FullscreenChoice.borderless(choice, s.gameBool(GameOptions.BORDERLESS_FULLSCREEN));
		s.setGame(GameOptions.BORDERLESS_FULLSCREEN, borderless);
		FullscreenSync.now(Minecraft.getInstance());
		boolean fullscreen = FullscreenChoice.fullscreen(choice);
		if (o.fullscreen().get() != fullscreen) {
			o.fullscreen().set(fullscreen);
		}
		changed = true;
		return true;
	}

	/**
	 * The options a preset is read back from: those this Minecraft has, but Graphics where its preset turns Custom as soon as one
	 * quality option is set on its own (1.21.11 and later: the preset still sets it first, for what it covers).
	 */
	private static boolean presetReads(SettingDescriptor<?> option) {
		return has(option) && !(option == VideoOptions.GRAPHICS && choices(VideoOptions.GRAPHICS) > 3);
	}

	/** A preset's value as {@code option} can hold it here (a distance within what this Java's memory allows). */
	private static Object fit(SettingDescriptor<?> option, Object value) {
		if (option instanceof IntSetting number && value instanceof Integer v) {
			return Math.max(number.min(), Math.min(v, max(number)));
		}
		return value;
	}

	/** Why {@code option} can't be used now, or null. */
	public static @Nullable String unavailable(SettingDescriptor<?> option) {
		if (option == VideoOptions.CHUNK_BUILDER && sodium()) {
			// Sodium builds chunks with its own code; Minecraft's option does nothing beside it.
			return "Sodium builds the world's chunks itself (its Chunk updates setting, in Video Settings › Performance)";
		}
		if (EntityCulling.owns(option) && !has(option)) {
			return "Needs the Entity Culling mod (installed with Automatic optimization in the Flint app)";
		}
		if (DynamicFps.owns(option) && !has(option)) {
			return "Needs the Dynamic FPS mod (installed with Automatic optimization in the Flint app)";
		}
		return has(option) ? null : "Not in this Minecraft version";
	}

	/** Whether Sodium (or a fork with its id) draws the world: Minecraft's Chunk builder does nothing then. */
	public static boolean sodium() {
		Boolean known = sodium;
		if (known == null) {
			sodium = known = net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("sodium");
		}
		return known;
	}

	private static @Nullable Boolean sodium;

	/** The Right Shift menu opened: notes the texture options, to reload textures on close only if they change. */
	public static void menuOpened() {
		Options o = options();
		texturesAtOpen = o == null ? Integer.MIN_VALUE : textures(o);
		changed = false;
	}

	/** The Right Shift menu closed: textures reloaded if mipmaps or filtering changed, then {@code options.txt} written. */
	public static void menuClosed() {
		DynamicFps.menuClosed();
		EntityCulling.menuClosed();
		Options o = options();
		if (o == null) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		if (texturesAtOpen != Integer.MIN_VALUE && textures(o) != texturesAtOpen) {
			mc.updateMaxMipLevel(o.mipmapLevels().get());
			mc.delayTextureReload();
		}
		texturesAtOpen = Integer.MIN_VALUE;
		if (changed) {
			changed = false;
			o.save();
		}
	}

	private static int textures(Options o) {
		return o.mipmapLevels().get() * 1_000_003 + McCompat.textureFiltering();
	}
}

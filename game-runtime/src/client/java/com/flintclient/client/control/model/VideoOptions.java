package com.flintclient.client.control.model;

import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Minecraft's own video options as the Right Shift menu's Graphics tab shows them. Flint keeps no copy: each row reads and
 * writes Minecraft's option itself (the platform's {@code MinecraftOptions}), so Minecraft's Video Settings and
 * {@code options.txt} always agree with the menu. Values are in the menu's units (percentages, whole steps, option
 * indexes); the defaults are Minecraft's. Pure data, free of Minecraft types.
 */
public final class VideoOptions {
	// ---------- display ----------
	/** Minecraft's Fullscreen (F11): no row of its own any more, {@link #FULLSCREEN_MODE} sets it. */
	public static final BoolSetting FULLSCREEN = new BoolSetting("fullscreen", "Fullscreen", "Minecraft's Fullscreen (F11)", false);
	/**
	 * Windowed, Borderless or Exclusive in one row ({@link FullscreenChoice}): Minecraft's Fullscreen and Flint's Borderless
	 * fullscreen together, which were two switches on two pages. macOS names Borderless "Native full screen" (its own full-screen
	 * Space). Every line.
	 */
	public static final OptionSetting FULLSCREEN_MODE = new OptionSetting("fullscreenMode", "Fullscreen mode", macOs()
		? "Native full screen is macOS full screen; F11 switches to the one picked here"
		: "Borderless is best for screen sharing and Alt+Tab; F11 switches to the one picked here", 0, "windowed", "Windowed", "borderless",
		macOs() ? "Native full screen" : "Borderless", "exclusive", "Exclusive");
	public static final BoolSetting VSYNC = new BoolSetting("enableVsync", "VSync",
		"Caps the frame rate to your monitor's refresh rate, without tearing", true);
	public static final IntSetting MAX_FPS = new IntSetting("maxFps", "Max framerate", "Unlimited: as many frames as your PC draws", 120, 10,
		260, 10, " FPS").named(260, "Unlimited");
	public static final IntSetting GUI_SCALE = new IntSetting("guiScale", "GUI scale", "The size of Minecraft's HUD and menus (Auto: the largest "
		+ "that fits)", 0, 0, 8, 1, "").named(0, "Auto");
	public static final IntSetting FOV = new IntSetting("fov", "Field of view", null, 70, 30, 110, 1, "").named(70, "Normal").named(110,
		"Quake Pro");
	public static final IntSetting BRIGHTNESS = new IntSetting("gamma", "Brightness", null, 50, 0, 100, 1, "%").named(0, "Moody").named(100,
		"Bright");
	public static final BoolSetting VIEW_BOBBING = new BoolSetting("bobView", "View bobbing", "The camera sways as you walk", true);

	// ---------- comfort (Minecraft's Accessibility options, 1.19 and later; not on 1.8.9) ----------
	public static final IntSetting FOV_EFFECTS = new IntSetting("fovEffectScale", "FOV effects", "How much sprinting and Speed change the "
		+ "field of view", 100, 0, 100, 1, "%").named(0, "Off");
	public static final IntSetting DISTORTION = new IntSetting("screenEffectScale", "Distortion effects", "How strongly Nausea and Nether "
		+ "portals warp the screen", 100, 0, 100, 1, "%").named(0, "Off");
	public static final IntSetting DARKNESS_PULSING = new IntSetting("darknessEffectScale", "Darkness pulsing", "How much the Darkness "
		+ "effect (the Warden, sculk shriekers) pulses", 100, 0, 100, 1, "%").named(0, "Off");
	public static final BoolSetting HIDE_LIGHTNING = new BoolSetting("hideLightningFlash", "Hide lightning flashes", "The sky doesn't "
		+ "flash white when lightning strikes", false);

	// ---------- quality ----------
	/**
	 * Fast, Fancy or Fabulous; Custom when one of the quality options was changed on its own (1.21.11 and later; the choice is
	 * left out where Minecraft has no Custom, see {@code MinecraftOptions.choices}).
	 */
	public static final OptionSetting GRAPHICS = new OptionSetting("graphics", "Graphics",
		"Minecraft's own graphics preset", 1, "fast", "Fast",
		"fancy", "Fancy", "fabulous", "Fabulous", "custom", "Custom");
	public static final IntSetting RENDER_DISTANCE = new IntSetting("renderDistance", "Render distance", "How far the world is drawn", 12, 2, 32,
		1, " chunks");
	public static final IntSetting SIMULATION_DISTANCE = new IntSetting("simulationDistance", "Simulation distance",
		"How far mobs move and crops grow in your own worlds", 12, 5, 32, 1, " chunks");
	public static final IntSetting ENTITY_DISTANCE = new IntSetting("entityDistanceScaling", "Entity distance", "How far away mobs and items are "
		+ "drawn", 100, 50, 500, 25, "%");
	public static final BoolSetting SMOOTH_LIGHTING = new BoolSetting("ao", "Smooth lighting", "Soft shadows in corners and under blocks", true);
	public static final OptionSetting CLOUDS = new OptionSetting("renderClouds", "Clouds", null, 2, "off", "Off", "fast", "Fast", "fancy",
		"Fancy");
	public static final OptionSetting PARTICLES = new OptionSetting("particles", "Particles", null, 0, "all", "All", "decreased", "Decreased",
		"minimal", "Minimal");
	public static final BoolSetting ENTITY_SHADOWS = new BoolSetting("entityShadows", "Entity shadows", "The round shadow under mobs and items",
		true);
	public static final IntSetting BIOME_BLEND = new IntSetting("biomeBlendRadius", "Biome blend", "How softly grass, water and leaf colors "
		+ "blend between biomes", 2, 0, 7, 1, "").named(0, "Off").named(1, "3×3").named(2, "5×5").named(3, "7×7").named(4, "9×9")
		.named(5, "11×11").named(6, "13×13").named(7, "15×15");
	public static final IntSetting MIPMAPS = new IntSetting("mipmapLevels", "Mipmap levels", "Smooths far-away textures; applied when the menu "
		+ "closes", 4, 0, 4, 1, "").named(0, "Off");

	// ---------- performance ----------
	public static final OptionSetting CHUNK_BUILDER = new OptionSetting("prioritizeChunkUpdates", "Chunk builder",
		"Threaded is the smoothest; the others show block changes at once but can stutter", 0, "none", "Threaded", "player_affected",
			"Semi-blocking", "nearby", "Blocking");

	// ---------- entities (Performance; the bundled Entity Culling mod's switches where it runs, control/platform/EntityCulling) ----------
	public static final BoolSetting CULL_ENTITIES = new BoolSetting("cullEntities", "Hide entities behind walls", "Mobs, players and items "
		+ "you can't see aren't drawn", true);
	public static final BoolSetting CULL_BLOCK_ENTITIES = new BoolSetting("cullBlockEntities", "Hide chests and signs behind walls",
		"Chests, signs, banners and heads you can't see aren't drawn", true);
	public static final BoolSetting TICK_CULLING = new BoolSetting("tickCulling", "Skip ticking hidden entities", "Entities you can't see "
		+ "skip their animation work until they come into view", true);
	public static final BoolSetting NAMETAGS_THROUGH_WALLS = new BoolSetting("nametagsThroughWalls", "Nametags through walls", "A hidden "
		+ "player's nametag still shows through walls, as without culling", true);

	// ---------- in the background (Performance; the bundled Dynamic FPS mod's settings where it runs, see BackgroundLimits) ----------
	public static final IntSetting UNFOCUSED_FPS = new IntSetting("unfocusedFps", "Unfocused FPS", "The frame rate while another window is "
		+ "in front of Minecraft", 1, 0, BackgroundLimits.SAME_AS_GAME, 1, " FPS").named(0, "Paused").named(BackgroundLimits.SAME_AS_GAME,
		"Same as game");
	public static final IntSetting UNFOCUSED_VOLUME = new IntSetting("unfocusedVolume", "Unfocused volume", "How loud the game is while "
		+ "another window is in front", 25, 0, 100, 5, "%").named(0, "Muted");
	public static final BoolSetting MINIMIZED_PAUSED = new BoolSetting("minimizedPaused", "Minimized: stop drawing", "Nothing is drawn and "
		+ "the sound is off while Minecraft is minimized", true);
	public static final IntSetting IDLE_AFTER = idleAfter();
	public static final IntSetting IDLE_FPS = new IntSetting("idleFps", "Idle FPS", "The frame rate once you're idle", 10, 1,
		BackgroundLimits.SAME_AS_GAME, 1, " FPS").named(BackgroundLimits.SAME_AS_GAME, "Same as game");
	/** Title screen and menus without a world: Minecraft holds them at 60 FPS; Same as game uses the Max framerate there too. */
	public static final OptionSetting MENU_FPS = new OptionSetting("menuFrameRate", "Menu frame rate", "The frame rate of the title "
		+ "screen and menus while no world is open", 0, "60", "60 FPS", "game", "Same as game");

	/**
	 * Performance › Preset ({@link PerformancePreset}): Max FPS, Balanced (Minecraft's defaults) or Quality sets the distances,
	 * graphics, clouds, particles, shadows and biome blend together; any other mix reads as Custom, which isn't picked.
	 */
	public static final OptionSetting PRESET = new OptionSetting("performancePreset", "Preset", "Sets the distances, graphics, "
		+ "clouds, particles and shadows together",
		PerformancePreset.BALANCED, "max_fps", "Max FPS", "balanced", "Balanced", "quality", "Quality", "custom", "Custom");

	/** Every option, in the order the Graphics tab lists them. */
	public static final List<SettingDescriptor<?>> ALL = List.of(PRESET, FULLSCREEN_MODE, VSYNC, MAX_FPS, MENU_FPS, GUI_SCALE, FOV, BRIGHTNESS,
		VIEW_BOBBING, GRAPHICS, RENDER_DISTANCE, SIMULATION_DISTANCE, ENTITY_DISTANCE, SMOOTH_LIGHTING, CLOUDS, PARTICLES, ENTITY_SHADOWS,
		BIOME_BLEND, MIPMAPS, CHUNK_BUILDER, FOV_EFFECTS, DISTORTION, DARKNESS_PULSING, HIDE_LIGHTNING, UNFOCUSED_FPS, UNFOCUSED_VOLUME,
		MINIMIZED_PAUSED, IDLE_AFTER, IDLE_FPS, CULL_ENTITIES, CULL_BLOCK_ENTITIES, TICK_CULLING, NAMETAGS_THROUGH_WALLS);

	/**
	 * Options a slider applies when it is let go, not at every step of a drag: each change makes Minecraft rebuild the world's
	 * chunks or its GUI, so dragging through ten values would do that ten times.
	 */
	private static final Set<SettingDescriptor<?>> ON_RELEASE = Set.of(GUI_SCALE, RENDER_DISTANCE, SIMULATION_DISTANCE, ENTITY_DISTANCE,
		BIOME_BLEND, MIPMAPS);

	private VideoOptions() {
	}

	private static IntSetting idleAfter() {
		IntSetting idle = new IntSetting("idleAfter", "Idle after", "How long without a key or mouse input before the Idle FPS applies",
			BackgroundLimits.IDLE_DEFAULT_STEP, 0, BackgroundLimits.idleSteps(), 1, "");
		for (int step = 0; step <= BackgroundLimits.idleSteps(); step++) {
			idle = idle.named(step, BackgroundLimits.idleLabel(step));
		}
		return idle;
	}

	private static boolean macOs() {
		String os = System.getProperty("os.name", "");
		return os.startsWith("Mac") || os.startsWith("Darwin");
	}

	/** The option with {@code id}, or null. */
	public static @Nullable SettingDescriptor<?> byId(String id) {
		for (SettingDescriptor<?> option : ALL) {
			if (option.id().equals(id)) {
				return option;
			}
		}
		return null;
	}

	/** Whether a slider for {@code option} applies its value when let go (see {@link #ON_RELEASE}). */
	public static boolean appliesOnRelease(SettingDescriptor<?> option) {
		return ON_RELEASE.contains(option);
	}
}

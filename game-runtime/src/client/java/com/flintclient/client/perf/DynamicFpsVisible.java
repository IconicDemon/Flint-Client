package com.flintclient.client.perf;

import net.minecraft.client.Minecraft;

/**
 * Dynamic FPS (in Flint's performance set) while the game is visible but not focused, for streamers and recordings: a state
 * set to "no limit" with VSync off (what Flint's launcher writes for hovered and unfocused, app perfcore.rs
 * {@code dynamic_fps_defaults}) draws exactly as the focused game does, at the player's own Max Framerate and VSync, instead of
 * Dynamic FPS's literal reading of it (uncapped, VSync forced off, the window's surface rebuilt on every focus change). A state
 * the player gave a real limit or VSync on is Dynamic FPS's as set. Minimised stays Dynamic FPS's own (nothing drawn). Read on
 * the client thread only; field reads, no allocation.
 */
public final class DynamicFpsVisible {
	/** Dynamic FPS's "no limit" (its -1), as its config hands it out. */
	static final int NO_LIMIT = 260;

	private DynamicFpsVisible() {
	}

	/** {@code DynamicFPSMod.targetFrameRate}, used only while the game isn't focused: "no limit" is the player's own limit. */
	public static int frameRate(int target) {
		if (target != NO_LIMIT) {
			return target;
		}
		try {
			return Minecraft.getInstance().options.framerateLimit().get();
		} catch (RuntimeException | LinkageError e) {
			return target;
		}
	}

	/** A state's VSync ({@code Config.enableVsync}): one with no limit and VSync off follows the player's VSync. */
	public static boolean vsync(boolean vsync, int rawTarget) {
		if (vsync || rawTarget != -1) {
			return vsync;
		}
		try {
			return Minecraft.getInstance().options.enableVsync().get();
		} catch (RuntimeException | LinkageError e) {
			return vsync;
		}
	}
}

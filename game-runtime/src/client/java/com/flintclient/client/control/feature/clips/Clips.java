package com.flintclient.client.control.feature.clips;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Where Recap (Flint's instant replay) is reached: {@link #service()}. Each Minecraft line installs the engine at start-up
 * ({@link RecapEngine#install}); until then (or on a line where capture can't run) {@link #service()} returns null and the UI
 * shows the card as unavailable.
 */
public final class Clips {
	/** The mod's id in the Right Shift catalog and settings (the UI's ClipMods.Recap card). */
	public static final String MOD_ID = "flint_clips";
	/** Default save key: F8 (GLFW key code; 26.3's SDL scancode is 65; 1.8.9's LWJGL2 KEY_F8 is 66). */
	public static final int DEFAULT_KEY_GLFW = 297;

	/**
	 * The save key in the line's own key codes (GLFW; an SDL scancode on 26.3; LWJGL2 on 1.8.9), or -1 for the line's F8.
	 * The settings UI sets it from the player's binding.
	 */
	public static volatile int saveKey = -1;
	/** True once the UI's own key handling calls {@link ClipService#saveLast()}: the line hook then stops watching the key. */
	public static volatile boolean keyHandledByUi;
	private static volatile long povExportBeat;

	/** A POV export drew a frame now: the live buffer rests while one runs (it would only fill with the viewer, and a second
	 * hardware encoder restarting at a window resize mid-export can make the GPU reset); it comes back by itself after. */
	public static void povExportBeat() {
		long now = System.nanoTime();
		povExportBeat = now == 0 ? 1 : now;
	}

	/** Whether a POV export drew a frame in the last two seconds. */
	public static boolean povExporting() {
		long beat = povExportBeat;
		return beat != 0 && System.nanoTime() - beat < 2_000_000_000L;
	}

	private static volatile @Nullable ClipService service;

	private Clips() {
	}

	public static @Nullable ClipService service() {
		return service;
	}

	public static void install(ClipService engine) {
		service = Objects.requireNonNull(engine);
	}
}

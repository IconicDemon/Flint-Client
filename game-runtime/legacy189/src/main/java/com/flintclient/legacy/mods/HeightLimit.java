package com.flintclient.legacy.mods;

import com.flintclient.legacy.module.HudBackend;

/**
 * Blocks left before the world's build limits (0 and 255 on 1.8.9): the 1.8.9 backend of the shared module, drawn by the shared HUD as on every line (its view reads
 * {@code platform.HudData}).
 */
public final class HeightLimit extends HudBackend {
	public HeightLimit() {
		super("height_limit", "height_limit");
	}
}

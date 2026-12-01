package com.flintclient.legacy.mods;

import com.flintclient.legacy.module.HudBackend;

/**
 * The 1.8.9 backend of one of the small HUD modules added in 1.0.5 (Battery, Custom Text, Chunk Counter, Entity Counter, Weather,
 * Block Above, Shape, Analog Clock): drawn by the shared HUD as on every line, its view reading 1.8.9's {@code platform.HudData}.
 */
public final class ExtraHud extends HudBackend {
	public ExtraHud(String id, String picture) {
		super(id, picture);
	}
}

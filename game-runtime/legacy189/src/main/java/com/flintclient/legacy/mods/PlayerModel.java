package com.flintclient.legacy.mods;

import com.flintclient.legacy.module.HudBackend;

/**
 * You, drawn on the HUD as the inventory draws you (Feather's Player Model): the 1.8.9 backend of the shared module, drawn by the
 * shared HUD as on every line (its view asks {@code platform.ItemPainter.player}, which uses 1.8.9's inventory model drawing).
 */
public final class PlayerModel extends HudBackend {
	public PlayerModel() {
		super("player_model", "playermodel");
	}
}

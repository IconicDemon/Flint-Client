package com.flintclient.legacy.mods;

import com.flintclient.legacy.module.HudBackend;

/**
 * Your mouse movement as a dot that trails where the view turned, from the player's yaw and pitch each frame (1.8.9 turns the view as it draws): the 1.8.9 backend of the shared module, drawn by the shared HUD as on every line (its view reads
 * {@code platform.HudData}).
 */
public final class Mousestrokes extends HudBackend {
	public Mousestrokes() {
		super("mousestrokes", "mousestrokes");
	}
}

package com.flintclient.legacy.mods;

import com.flintclient.legacy.module.HudBackend;

/**
 * Your yaw and pitch, as F3 shows them: the 1.8.9 backend of the shared module, drawn by the shared HUD as on every line (its view reads
 * {@code platform.HudData}).
 */
public final class ViewAngles extends HudBackend {
	public ViewAngles() {
		super("view_angles", "view_angles");
	}
}

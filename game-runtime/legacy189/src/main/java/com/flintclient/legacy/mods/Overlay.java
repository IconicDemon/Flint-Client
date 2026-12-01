package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.VisualMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;

/**
 * Overlay on 1.8.9: the fire overlay normal, lowered or hidden; the pumpkin blur, the underwater tint and the portal swirl hidden
 * when asked. Only what is drawn on your own screen. 1.8.9 has no powder snow; its nausea wobble is the camera's own warp (shared
 * with the portal's), so that row isn't offered.
 */
public final class Overlay extends Module {
	/** How far Low lowers the fire (as on every line). */
	public static final float LOW_FIRE = 0.3F;
	public final Setting.Choice fire = option(VisualMods.Overlay.FIRE);
	public final Setting.Bool pumpkin = bool(VisualMods.Overlay.PUMPKIN);
	public final Setting.Bool underwater = bool(VisualMods.Overlay.UNDERWATER);
	public final Setting.Bool portal = bool(VisualMods.Overlay.PORTAL);

	public Overlay() {
		super(VisualMods.Overlay.ID, "overlay");
	}

	/** 0 as vanilla, 1 lowered, 2 hidden. */
	public int fireMode() {
		return enabled() ? fire.index() : 0;
	}

	public boolean hidePumpkin() {
		return enabled() && pumpkin.on();
	}

	public boolean hideUnderwater() {
		return enabled() && underwater.on();
	}

	public boolean hidePortal() {
		return enabled() && portal.on();
	}
}

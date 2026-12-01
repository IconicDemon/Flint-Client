package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.VisualMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;

/**
 * The 1.8.9 card of GUI Scale (Auto, 1, 1.5, 2, 2.5, 3, 3.5, 4, 5). The scaling itself is {@code GuiScale189} with
 * {@code WindowScaleMixin}, which read the shared module's state; this backend is what puts the card and its Scale row in the
 * Right Shift menu on 1.8.9 ({@code Engine189} hides a mod without one, which hid GUI Scale there until round 13's audit).
 */
public final class GuiScale extends Module {
	public final Setting.Choice scale = option(VisualMods.GuiScale.SCALE);

	public GuiScale() {
		super(VisualMods.GuiScale.ID, "uiscaling");
	}
}

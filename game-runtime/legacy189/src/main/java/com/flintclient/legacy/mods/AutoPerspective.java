package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.CameraViews;
import com.flintclient.client.control.model.mods.CameraMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.Minecraft;

/**
 * Auto Perspective on 1.8.9: your chosen view while you ride a boat, minecart or animal, and your own view back when you get off
 * (pressing F5 yourself keeps your choice until then); Snaplook comes first (both through {@link Snaplook#views}). 1.8.9 has no
 * elytra and no swimming, so those rows aren't offered.
 */
public final class AutoPerspective extends Module {
	public final Setting.Bool vehicle = bool(CameraMods.AutoPerspective.VEHICLE);
	public final Setting.Choice vehicleView = option(CameraMods.AutoPerspective.VEHICLE_VIEW);

	public AutoPerspective() {
		super(CameraMods.AutoPerspective.ID, "autoperspective");
	}

	@Override
	public void tick() {
		Snaplook.views(false);
	}

	@Override
	protected void onDisable() {
		Snaplook.views(true);
	}

	/** The view wanted now, or NONE. */
	int view(Minecraft mc) {
		if (vehicle.on() && mc.player.vehicle != null) {
			return vehicleView.index();
		}
		return CameraViews.NONE;
	}
}

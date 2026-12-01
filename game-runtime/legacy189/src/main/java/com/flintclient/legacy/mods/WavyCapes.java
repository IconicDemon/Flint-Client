package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.VisualMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;

/**
 * Wavy Capes on 1.8.9, as on every line (26.3's {@code Mc263Capes}; the cloths are the shared {@code CapeCloth} and
 * {@code CapeSim}): capes players wear hang and move like cloth, smooth or blocky, Realistic by default, with the same settings
 * and defaults. {@link WavyCapesRender} draws them in place of Minecraft's single cape box ({@code mixin/WavyCapes189Mixin}).
 */
public final class WavyCapes extends Module {
	public final Setting.Choice style = option(VisualMods.WavyCapes.STYLE);
	public final Setting.Choice windMode = option(VisualMods.WavyCapes.WIND_MODE);
	public final Setting.Choice movement = option(VisualMods.WavyCapes.MOVEMENT);
	public final Setting.Bool others = bool(VisualMods.WavyCapes.OTHERS);
	public final Setting.Int gravity = integer(VisualMods.WavyCapes.GRAVITY);
	public final Setting.Int height = integer(VisualMods.WavyCapes.HEIGHT);
	public final Setting.Int sideways = integer(VisualMods.WavyCapes.SIDEWAYS);
	public final Setting.Bool gravityVector = bool(VisualMods.WavyCapes.GRAVITY_VECTOR);

	public WavyCapes() {
		super(VisualMods.WavyCapes.ID, "wavy_capes");
	}

	@Override
	protected void onDisable() {
		WavyCapesRender.clear();
	}

	@Override
	public void tick() {
		WavyCapesRender.tick(this);
	}
}

package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.FogPlan;
import com.flintclient.client.control.model.mods.VisualMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.Minecraft;

/**
 * Fog Customizer on 1.8.9: the fog 1.8.9 just set up, run through the shared {@link FogPlan} (Custom Fog's Default, Water, Nether
 * and two dimension configs; No fog and the distance multiplier in the open; clear water and lava), then given back to 1.8.9's GL
 * fog as a linear ramp; the fog colour in the open when overridden. Blindness keeps Minecraft's fog; the sky's own fog pass is
 * left alone. 1.8.9 has no powder snow, so that config isn't offered.
 */
public final class FogCustomizer extends Module {
	public final Setting.Bool noFog = bool(VisualMods.FogCustomizer.NO_FOG);
	public final Setting.Int distance = integer(VisualMods.FogCustomizer.DISTANCE);
	public final Setting.Bool overrideColor = bool(VisualMods.FogCustomizer.OVERRIDE_COLOR);
	public final Setting.Color color = color(VisualMods.FogCustomizer.COLOR);
	public final Setting.Bool clearWater = bool(VisualMods.FogCustomizer.CLEAR_WATER);
	public final Setting.Bool clearLava = bool(VisualMods.FogCustomizer.CLEAR_LAVA);
	private final FogPlan.Distances fog = new FogPlan.Distances();
	private final float[] result = new float[2];

	public FogCustomizer() {
		super(VisualMods.FogCustomizer.ID, "customfog");
		for (VisualMods.FogCustomizer.Config c : new VisualMods.FogCustomizer.Config[] {VisualMods.FogCustomizer.DEFAULT,
			VisualMods.FogCustomizer.WATER, VisualMods.FogCustomizer.NETHER, VisualMods.FogCustomizer.DIMENSION_1,
			VisualMods.FogCustomizer.DIMENSION_2}) {
			reads(c.enabled(), c.type(), c.linearStart(), c.linearEnd(), c.exp(), c.exp2());
		}
		reads(VisualMods.FogCustomizer.DIMENSION_1_ID, VisualMods.FogCustomizer.DIMENSION_2_ID);
	}

	/** 1.8.9's dimension as the shared configs name it. */
	public static String dimension(int id) {
		switch (id) {
			case -1:
				return "minecraft:the_nether";
			case 1:
				return "minecraft:the_end";
			default:
				return "minecraft:overworld";
		}
	}

	/**
	 * The fog to use, or null to leave Minecraft's: {@code medium} where the camera is, {@code start}/{@code end} the linear fog
	 * 1.8.9 set (in the open), {@code density} its exponential one (water, lava). Returns {start, end} of a linear fog (reused).
	 */
	public float[] plan(FogPlan.Medium medium, boolean blind, int dimension, float start, float end, float density) {
		if (blind) {
			return null;
		}
		float view = FogPlan.view(Minecraft.getInstance().options.viewDistance);
		switch (medium) {
			case AIR:
				fog.set(start, end);
				break;
			case WATER:
				// 1.8.9's water fog is exponential: as a ramp, it reaches 95% at 3 / density.
				fog.set(0, density > 0 ? 3 / density : view);
				break;
			case LAVA:
				if (!clearLava.on()) {
					return null;
				}
				fog.set(0, density > 0 ? 3 / density : 1);
				break;
			default:
				return null;
		}
		FogPlan.adjust(fog, medium, false, dimension(dimension), view, state(), false);
		result[0] = fog.environmentalStart;
		result[1] = fog.environmentalEnd;
		return result;
	}

	/** Whether the fog colour is overridden here. */
	public boolean overridesColor(FogPlan.Medium medium) {
		return FogPlan.overridesColor(medium, state());
	}
}

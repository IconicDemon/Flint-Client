package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.VisualMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;

/**
 * Weather Changer on 1.8.9: the client world's rain and thunder levels as the sky, rain and snow read them (Default leaves the
 * world's own), and the rain and snow columns tinted to the chosen colour. The world's real weather is untouched.
 */
public final class WeatherChanger extends Module {
	public final Setting.Choice mode = option(VisualMods.WeatherChanger.MODE);
	public final Setting.Color color = color(VisualMods.WeatherChanger.COLOR);
	public final Setting.Int rainStrength = integer(VisualMods.WeatherChanger.RAIN);
	public final Setting.Int thunderStrength = integer(VisualMods.WeatherChanger.THUNDER);

	public WeatherChanger() {
		super(VisualMods.WeatherChanger.ID, "weatherchanger");
	}

	public float rain(float vanilla) {
		switch (mode.index()) {
			case 1:
				return 0;
			case 2:
			case 3:
			case 4:
				return rainStrength.value() / 100F;
			default:
				return vanilla;
		}
	}

	public float thunder(float vanilla) {
		switch (mode.index()) {
			case 1:
			case 2:
			case 4:
				return 0;
			case 3:
				return thunderStrength.value() / 100F;
			default:
				return vanilla;
		}
	}

	/** Snow mode: snow falls everywhere it would rain (and in dry biomes too), never rain. */
	public boolean snowing() {
		return enabled() && mode.index() == 4;
	}

	/** One channel (0 red, 1 green, 2 blue) of a rain or snow column's colour. */
	public float tint(int channel, float vanilla) {
		int rgb = color.rgb();
		return vanilla * ((rgb >> (16 - 8 * channel)) & 255) / 255F;
	}
}

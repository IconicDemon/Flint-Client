package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.Mc263Weather;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Weather Changer's Snow mode on this line: the weather renderer asks itself what falls at a spot (rain or snow columns,
 * splashes and rain sounds); snow in place of rain. Only where the chunk is loaded: the biome's own answer is the one changed,
 * not the "nothing, no chunk here" one before it.
 */
@Mixin(WeatherEffectRenderer.class)
abstract class PrecipitationMixin {
	@ModifyReturnValue(method = "getPrecipitationAt", at = @At(value = "RETURN", ordinal = 1))
	private Biome.Precipitation flint$snow(Biome.Precipitation vanilla) {
		return Mc263Weather.precipitation(vanilla);
	}
}

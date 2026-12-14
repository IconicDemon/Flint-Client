package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.Mc263Weather;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Weather Changer's Snow mode: what falls at a spot as the client sees it (rain or snow columns, splashes and rain sounds all
 * ask the client level here), snow in place of rain. Only where the chunk is loaded: the biome's own answer is the one
 * changed, not the "nothing, no chunk here" one before it.
 */
@Mixin(ClientLevel.class)
abstract class PrecipitationMixin {
	@ModifyReturnValue(method = "getPrecipitationAt", at = @At(value = "RETURN", ordinal = 1))
	private Biome.Precipitation flint$snow(Biome.Precipitation vanilla) {
		return Mc263Weather.precipitation(vanilla);
	}
}

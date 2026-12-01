package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.Mc263Weather;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Weather Changer's Snow mode on 1.19.x: the level renderer's rain and snow columns and its rain splashes and sounds ask the
 * biome what falls and whether it is warm enough to rain; in Snow mode every biome has weather and it is never warm enough.
 */
@Mixin(LevelRenderer.class)
abstract class PrecipitationMixin {
	@ModifyExpressionValue(method = {"renderSnowAndRain", "tickRain"}, at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/biome/Biome;getPrecipitation()Lnet/minecraft/world/level/biome/Biome$Precipitation;"))
	private Biome.Precipitation flint$snow(Biome.Precipitation vanilla) {
		return Mc263Weather.precipitation(vanilla);
	}

	@ModifyExpressionValue(method = {"renderSnowAndRain", "tickRain"}, at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/biome/Biome;warmEnoughToRain(Lnet/minecraft/core/BlockPos;)Z"))
	private boolean flint$neverRain(boolean vanilla) {
		return vanilla && !Mc263Weather.snowing();
	}
}

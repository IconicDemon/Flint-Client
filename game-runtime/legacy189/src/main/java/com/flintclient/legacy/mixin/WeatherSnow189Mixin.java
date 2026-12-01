package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Weather Changer's Snow mode on 1.8.9: the columns are drawn as snow in every biome (a dry one included: it "can snow", and
 * every spot is cold enough), and no rain splashes or rain sounds play.
 */
@Mixin(GameRenderer.class)
abstract class WeatherSnow189Mixin {
	private static boolean flint$snowing() {
		return Flint.ready() && Flint.modules().weatherChanger.snowing();
	}

	@ModifyExpressionValue(method = "renderSnowAndRain(F)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/biome/Biome;isSnowy()Z"))
	private boolean flint$anyBiome(boolean vanilla) {
		return vanilla || flint$snowing();
	}

	@ModifyExpressionValue(method = "renderSnowAndRain(F)V", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/biome/source/BiomeSource;adjustTemperatureForHeight(FI)F"))
	private float flint$cold(float vanilla) {
		return flint$snowing() ? 0.0F : vanilla;
	}

	@ModifyExpressionValue(method = "tickRain()V", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/biome/Biome;isRainy()Z"))
	private boolean flint$noRainSplashes(boolean vanilla) {
		return vanilla && !flint$snowing();
	}
}

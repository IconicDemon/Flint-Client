package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.Mc263Visuals;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Overlay's Night Vision: its glow steady to the end, or none at all (Minecraft's lightmap and fog both ask this one method,
 * only while you have the effect). Minecraft 26.2 and later name it nightVisionScale.
 */
@Mixin(GameRenderer.class)
abstract class NightVisionMixin {
	@com.llamalad7.mixinextras.injector.ModifyReturnValue(method = "nightVisionScale", at = @At("RETURN"))
	private static float flint$nightVision(float vanilla) {
		return Mc263Visuals.nightVision(vanilla);
	}
}

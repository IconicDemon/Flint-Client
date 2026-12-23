package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.Mc263Visuals;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Overlay's Night Vision: its glow steady to the end, or none at all (Minecraft's lightmap and fog both ask this one method,
 * only while you have the effect). On 1.21.11, 1.21.10, 1.21.1, 1.19.2 and 1.19 (the overlays built on this one) Minecraft
 * names it getNightVisionScale.
 */
@Mixin(GameRenderer.class)
abstract class NightVisionMixin {
	@com.llamalad7.mixinextras.injector.ModifyReturnValue(method = "getNightVisionScale", at = @At("RETURN"))
	private static float flint$nightVision(float vanilla) {
		return Mc263Visuals.nightVision(vanilla);
	}
}

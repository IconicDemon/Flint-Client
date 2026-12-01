package com.flintclient.legacy.mixin;

import com.flintclient.legacy.mods.WavyCapesRender;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.entity.PlayerRenderer;
import net.minecraft.client.render.entity.layer.CapeLayer;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.platform.GlStateManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Wavy Capes: once Minecraft's cape layer has passed its checks, bound the cape and pushed its matrix, Flint's cloth is drawn
 * behind the shoulders in place of Minecraft's lean and box (WavyCapesRender.draw decides; otherwise Minecraft goes on).
 */
@Mixin(CapeLayer.class)
abstract class WavyCapes189Mixin {
	@Shadow
	@Final
	private PlayerRenderer parent;

	@Inject(method = "render(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;FFFFFFF)V",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/platform/GlStateManager;pushMatrix()V", shift = At.Shift.AFTER),
		cancellable = true)
	private void flint$cloth(ClientPlayerEntity player, float limbAngle, float limbDistance, float tickDelta, float age, float headYaw,
		float pitch, float scale, CallbackInfo ci) {
		ModelPart cape = ((WavyCapesModelAccessor189) parent.getModel()).flint$cape();
		GlStateManager.translatef(0, 0, 0.125F);
		if (WavyCapesRender.draw(player, cape, tickDelta)) {
			GlStateManager.popMatrix();
			ci.cancel();
		} else {
			GlStateManager.translatef(0, 0, -0.125F);
		}
	}
}

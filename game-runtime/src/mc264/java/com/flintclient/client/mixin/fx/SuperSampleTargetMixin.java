package com.flintclient.client.mixin.fx;

import com.flintclient.client.control.fx.SuperSample;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.renderer.GameRenderer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Render quality ({@link SuperSample}): while the world is drawn, the game renderer's main target is the larger one, for the
 * level renderer (through the getter) and for the game renderer's own reads of its field in the world and hand passes.
 */
@Mixin(GameRenderer.class)
abstract class SuperSampleTargetMixin {
	@Inject(method = "mainRenderTarget", at = @At("HEAD"), cancellable = true)
	private void flint$renderQuality(CallbackInfoReturnable<RenderTarget> cir) {
		RenderTarget big = SuperSample.target();
		if (big != null) {
			cir.setReturnValue(big);
		}
	}

	@ModifyExpressionValue(method = {"render3dHud", "renderItemInHand", "integrate3DHudDepth"}, require = 0, at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
		target = "Lnet/minecraft/client/renderer/GameRenderer;mainRenderTarget:Lcom/mojang/blaze3d/pipeline/RenderTarget;"))
	private RenderTarget flint$renderQualityField(RenderTarget main) {
		RenderTarget big = SuperSample.target();
		return big != null ? big : main;
	}
}

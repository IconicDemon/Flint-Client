package com.flintclient.client.mixin.fx;

import com.flintclient.client.control.fx.SuperSample;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Render quality ({@link SuperSample}): a render pass into the 2x target while the world is drawn at a smaller scale gets the
 * drawn corner as its viewport, not the texture's full size, so a scale step changes only this and never allocates.
 */
@Mixin(com.mojang.blaze3d.opengl.GlCommandEncoder.class)
abstract class SuperSampleViewportMixin {
	@WrapOperation(method = "createRenderPass(Ljava/util/function/Supplier;Lcom/mojang/blaze3d/textures/GpuTextureView;Ljava/util/OptionalInt;Lcom/mojang/blaze3d/textures/GpuTextureView;Ljava/util/OptionalDouble;)Lcom/mojang/blaze3d/systems/RenderPass;", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/opengl/GlStateManager;_viewport(IIII)V"))
	private void flint$renderQualityViewport(int x, int y, int w, int h, Operation<Void> viewport) {
		viewport.call(x, y, SuperSample.viewportWidth(w, h), SuperSample.viewportHeight(w, h));
	}
}

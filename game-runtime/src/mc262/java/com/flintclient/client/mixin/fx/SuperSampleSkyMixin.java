package com.flintclient.client.mixin.fx;

import com.flintclient.client.control.fx.SuperSample;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.renderer.SkyRenderer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Render quality ({@link SuperSample}): the sky draws into the larger target too (it keeps the main target it was made with). */
@Mixin(SkyRenderer.class)
abstract class SuperSampleSkyMixin {
	@ModifyExpressionValue(method = {"renderSkyDisc", "renderDarkDisc"}, require = 0, at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
		target = "Lnet/minecraft/client/renderer/SkyRenderer;renderTarget:Lcom/mojang/blaze3d/pipeline/RenderTarget;"))
	private RenderTarget flint$renderQualitySky(RenderTarget main) {
		RenderTarget big = SuperSample.target();
		return big != null ? big : main;
	}
}

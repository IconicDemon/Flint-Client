package com.flintclient.qa.mixin;

import com.flintclient.qa.QaStamp;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.textures.GpuTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * QaStamp on 26.4: the frame number painted into the finished picture (the main render target, with the GUI on it) just
 * before it is copied to the window, and the present call timed. 26.4 has no region clears, so each block is a small white or
 * black image written into the target (any backend; the target must take copies, which the main target does). Dev only.
 */
@Mixin(Minecraft.class)
abstract class FrameStampMixin {
	private static NativeImage white;
	private static NativeImage black;

	private static NativeImage block(int size, int abgr) {
		NativeImage image = new NativeImage(size, size, false);
		image.fillRect(0, 0, size, size, abgr);
		return image;
	}

	@Inject(method = "renderFrame", at = @At(value = "INVOKE",
		target = "Lcom/mojang/renderpearl/api/device/GpuSurface;blitFromTexture(Lcom/mojang/renderpearl/api/commands/CommandEncoder;Lcom/mojang/renderpearl/api/textures/GpuTextureView;)V"))
	private void flintqa$stamp(boolean advanceGameTime, CallbackInfo ci) {
		if (!QaStamp.active()) {
			return;
		}
		RenderTarget target = ((Minecraft) (Object) this).gameRenderer.mainRenderTarget();
		GpuTexture color = target.getColorTexture();
		if (color == null || (color.usage() & GpuTexture.USAGE_COPY_DST) == 0) {
			return;
		}
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		int size = Math.min(QaStamp.BLOCK, Math.max(4, target.width / (QaStamp.BLOCKS + 2)));
		if (white == null || white.getWidth() != size) {
			if (white != null) {
				white.close();
				black.close();
			}
			white = block(size, 0xFFFFFFFF);
			black = block(size, 0xFF000000);
		}
		for (int i = 0; i < QaStamp.BLOCKS; i++) {
			(QaStamp.white(i) ? white : black).writeToGpuTexture(encoder, color, 0, 0, i * size, 0);
		}
	}

	@Inject(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;present()V"))
	private void flintqa$beforePresent(boolean advanceGameTime, CallbackInfo ci) {
		QaStamp.beforePresent();
	}

	@Inject(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;present()V", shift = At.Shift.AFTER))
	private void flintqa$afterPresent(boolean advanceGameTime, CallbackInfo ci) {
		QaStamp.afterPresent();
	}
}

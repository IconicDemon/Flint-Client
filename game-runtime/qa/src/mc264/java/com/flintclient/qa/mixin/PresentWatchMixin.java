package com.flintclient.qa.mixin;

import com.flintclient.qa.QaPresentGl;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** QaPresentWatch on 26.4: each frame just before the window surface presents it. Dev only. */
@Mixin(Minecraft.class)
abstract class PresentWatchMixin {
	@Inject(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;present()V"))
	private void flintqa$watch(boolean advanceGameTime, CallbackInfo ci) {
		QaPresentGl.beforeSwap();
	}
}

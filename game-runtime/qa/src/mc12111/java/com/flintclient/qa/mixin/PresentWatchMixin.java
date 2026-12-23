package com.flintclient.qa.mixin;

import com.flintclient.qa.QaPresentGl;
import com.mojang.blaze3d.systems.RenderSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** QaPresentWatch on 1.21.11: the finished frame looked at just before glfwSwapBuffers shows it. Dev only. */
@Mixin(RenderSystem.class)
abstract class PresentWatchMixin {
	@Inject(method = "flipFrame(Lcom/mojang/blaze3d/platform/Window;Lcom/mojang/blaze3d/TracyFrameCapture;)V", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwSwapBuffers(J)V", remap = false))
	private static void flintqa$watch(com.mojang.blaze3d.platform.Window window, com.mojang.blaze3d.TracyFrameCapture tracy, CallbackInfo ci) {
		QaPresentGl.beforeSwap();
	}
}

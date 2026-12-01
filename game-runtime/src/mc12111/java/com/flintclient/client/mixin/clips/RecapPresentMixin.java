package com.flintclient.client.mixin.clips;

import com.flintclient.client.clips.RecapHooks;
import com.mojang.blaze3d.systems.RenderSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Recap's frame grab: the finished back buffer, right before glfwSwapBuffers (1.21.11 to 1.19: RenderSystem.flipFrame). */
@Mixin(RenderSystem.class)
abstract class RecapPresentMixin {
	@Inject(method = "flipFrame", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwSwapBuffers(J)V", remap = false))
	private static void flint$recapFrame(CallbackInfo callback) {
		RecapHooks.beforePresent();
	}
}

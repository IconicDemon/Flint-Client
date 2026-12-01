package com.flintclient.client.mixin.feature;

import com.mojang.blaze3d.platform.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 26.2: the window is never a GLFW soft fullscreen one (SoftFullscreenMixin), so Minecraft mustn't take the row a soft
 * fullscreen window adds off its framebuffer: Flint's borderless window (FullscreenWindowMixin) is its full size.
 */
@Mixin(Window.class)
abstract class WindowSoftScreenMixin {
	@Inject(method = "isSoftScreen", at = @At("HEAD"), cancellable = true)
	private void flint$neverSoft(CallbackInfoReturnable<Boolean> cir) {
		cir.setReturnValue(false);
	}
}

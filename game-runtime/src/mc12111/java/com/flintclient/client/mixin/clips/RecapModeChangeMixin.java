package com.flintclient.client.mixin.clips;

import com.flintclient.client.clips.RecapHooks;
import com.mojang.blaze3d.platform.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Recap: right before the window changes display mode (F11, the fullscreen option, a new fullscreen resolution), no capture
 * readback may be in flight or mapped: a screen mode change can invalidate mapped GPU memory, and the encoder thread reading a
 * pixel buffer across it took the game and the display driver down (1.21.11 at 1440p, F11).
 */
@Mixin(Window.class)
abstract class RecapModeChangeMixin {
	@Inject(method = "setMode", at = @At("HEAD"))
	private void flint$beforeModeChange(CallbackInfo callback) {
		RecapHooks.beforeModeChange();
	}
}

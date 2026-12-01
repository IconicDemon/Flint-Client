package com.flintclient.legacy.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Dynamic FPS (1.8.9 port), when installed: a state with no limit and VSync off keeps the player's own VSync, so a focus change
 * no longer switches VSync ({@code Display.setVSyncEnabled}) while the game is recorded or streamed.
 */
@Pseudo
@Mixin(targets = "net.lostluma.dynamic_fps.impl.fabric.config.Config", remap = false)
abstract class DynamicFpsVsyncMixin {
	@Shadow(remap = false)
	private int frameRateTarget;

	@Inject(method = "enableVsync()Z", at = @At("RETURN"), cancellable = true, require = 0, remap = false)
	private void flint$visibleVsync(CallbackInfoReturnable<Boolean> callback) {
		if (callback.getReturnValueZ() || frameRateTarget != -1) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		if (mc != null && mc.options != null) {
			callback.setReturnValue(mc.options.vsync);
		}
	}
}

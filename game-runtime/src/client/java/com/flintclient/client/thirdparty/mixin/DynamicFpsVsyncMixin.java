package com.flintclient.client.thirdparty.mixin;

import com.flintclient.client.perf.DynamicFpsVisible;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Dynamic FPS, when installed: a state with no limit and VSync off keeps the player's own VSync ({@link DynamicFpsVisible}),
 * so focus changes no longer switch VSync and rebuild the window's surface.
 */
@Pseudo
@Mixin(targets = "dynamic_fps.impl.config.Config", remap = false)
abstract class DynamicFpsVsyncMixin {
	@Shadow(remap = false)
	private int frameRateTarget;

	@ModifyReturnValue(method = "enableVsync()Z", at = @At("RETURN"), require = 0, remap = false)
	private boolean flint$visibleVsync(boolean vsync) {
		return DynamicFpsVisible.vsync(vsync, frameRateTarget);
	}
}

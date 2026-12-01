package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.gui.overlay.DebugOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Streamer Mode's "Hide coordinates" on 1.8.9: F3 as Minecraft's own "Reduced Debug Info" shows it (no position, block, chunk
 * or facing lines). The option itself is never written.
 */
@Mixin(DebugOverlay.class)
public abstract class StreamerDebugMixin {
	@ModifyReturnValue(method = "showReducedInfo", at = @At("RETURN"))
	private boolean flint$streamer(boolean reduced) {
		return reduced || Flint.ready() && Flint.modules().streamerMode.enabled() && Flint.modules().streamerMode.hideCoordinates.on();
	}
}

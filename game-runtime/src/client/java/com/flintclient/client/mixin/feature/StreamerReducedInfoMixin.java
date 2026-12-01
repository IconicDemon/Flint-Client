package com.flintclient.client.mixin.feature;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Streamer Mode's "Hide coordinates": F3 as Minecraft's own "Reduced Debug Info" shows it (no position, block, chunk or facing
 * lines), the same switch a server can set. Only what this client shows changes; the option itself is never written.
 */
@Mixin(Minecraft.class)
abstract class StreamerReducedInfoMixin {
	@ModifyReturnValue(method = "showOnlyReducedInfo", at = @At("RETURN"))
	private boolean flint$streamerCoordinates(boolean reduced) {
		return reduced || com.flintclient.client.control.platform.Mc263Streamer.hideCoordinates();
	}
}

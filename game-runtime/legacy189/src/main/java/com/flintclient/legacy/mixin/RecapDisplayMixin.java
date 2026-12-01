package com.flintclient.legacy.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Recap's frame grab ({@code recap.RecapGrab189}): right before the buffer swap, when the back buffer holds the finished frame (the
 * world, the HUD and any screen). A field check while Recap is off.
 */
@Mixin(Minecraft.class)
abstract class RecapDisplayMixin {
	@Shadow
	public int width;
	@Shadow
	public int height;

	@Inject(method = "updateDisplay", at = @At("HEAD"))
	private void flint$recapGrab(CallbackInfo ci) {
		com.flintclient.legacy.recap.Recap189.beforePresent((Minecraft) (Object) this, width, height);
	}
}

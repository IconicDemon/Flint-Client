package com.flintclient.qa.mixin;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * With {@code -Dflint.qa.noGrab=true} a QA game never takes the cursor: a game on the hidden desktop is still its thread's
 * active window, and grabbing (GLFW's disabled cursor) clips the cursor for the whole PC, the owner's included. Tours turn the
 * camera themselves (QaFrames.turn), so nothing they measure needs the grab.
 */
@Mixin(MouseHandler.class)
abstract class QaNoGrabMixin {
	private static final boolean NO_GRAB = Boolean.getBoolean("flint.qa.noGrab");

	@Inject(method = "grabMouse", at = @At("HEAD"), cancellable = true, require = 0)
	private void flintqa$noGrab(CallbackInfo ci) {
		if (NO_GRAB) {
			ci.cancel();
		}
	}
}

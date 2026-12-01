package com.flintclient.qa.legacy.mixin;

import net.minecraft.client.Mouse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * With {@code -Dflint.qa.noGrab=true} a 1.8.9 QA game never takes the cursor (LWJGL 2's Mouse.setGrabbed clips it for the whole
 * PC while the hidden window is its thread's active one) nor moves it (unlock centres the system cursor). The game's own focus
 * state is unchanged; tours turn the camera themselves.
 */
@Mixin(Mouse.class)
abstract class QaNoGrabMixin {
	private static final boolean NO_GRAB = Boolean.getBoolean("flint.qa.noGrab");

	@Inject(method = "lock", at = @At("HEAD"), cancellable = true, require = 0)
	private void flintqa$noLock(CallbackInfo ci) {
		if (NO_GRAB) {
			ci.cancel();
		}
	}

	@Inject(method = "unlock", at = @At("HEAD"), cancellable = true, require = 0)
	private void flintqa$noUnlock(CallbackInfo ci) {
		if (NO_GRAB) {
			ci.cancel();
		}
	}
}

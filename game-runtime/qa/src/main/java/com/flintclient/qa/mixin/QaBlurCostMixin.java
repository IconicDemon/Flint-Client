package com.flintclient.qa.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Times the Motion Blur's passes (QaBlurCost): GL timestamps at the start and every return of Flint's {@code MotionBlur.early}
 * and {@code MotionBlur.late}, the two places it draws in a frame. Pseudo: without Flint's runtime (a vanilla run) there is
 * nothing to time and nothing fails.
 */
@Pseudo
@Mixin(targets = "com.flintclient.client.control.fx.MotionBlur", remap = false)
abstract class QaBlurCostMixin {
	@Inject(method = "early", at = @At("HEAD"), require = 0, remap = false)
	private static void flintqa$earlyBegin(CallbackInfo ci) {
		com.flintclient.qa.QaBlurCost.begin();
	}

	@Inject(method = "early", at = @At("RETURN"), require = 0, remap = false)
	private static void flintqa$earlyEnd(CallbackInfo ci) {
		com.flintclient.qa.QaBlurCost.end();
	}

	@Inject(method = "late", at = @At("HEAD"), require = 0, remap = false)
	private static void flintqa$lateBegin(CallbackInfo ci) {
		com.flintclient.qa.QaBlurCost.begin();
	}

	@Inject(method = "late", at = @At("RETURN"), require = 0, remap = false)
	private static void flintqa$lateEnd(CallbackInfo ci) {
		com.flintclient.qa.QaBlurCost.end();
	}
}

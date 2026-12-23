package com.flintclient.qa.mixin;

import com.flintclient.qa.FlintQa;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** After each client tick, the tour's next step (client thread, 20 times a second). */
@Mixin(Minecraft.class)
abstract class MinecraftMixin {
	@Inject(method = "tick()V", at = @At("TAIL"), require = 1)
	private void flintqa$tick(CallbackInfo ci) {
		if (FlintQa.ENABLED) {
			FlintQa.tick((Minecraft) (Object) this);
		}
	}

	/**
	 * QaHiRate: the window stays active (as the probe set it) while a run is on. Other QA games on the hidden desktop take the
	 * focus back and forth, and a GLFW focus change would stop the camera turning for reasons that have nothing to do with the
	 * input path being measured. 26.x keeps its focus in Window (no such method there).
	 */
	@Inject(method = "setWindowActive", at = @At("HEAD"), cancellable = true, require = 0)
	private void flintqa$holdFocus(boolean active, CallbackInfo ci) {
		if (com.flintclient.qa.QaHiRate.running()) {
			ci.cancel();
		}
	}

	/** Each rendered frame, for the "frames" step (QaFrames). */
	@Inject(method = "runTick", at = @At("HEAD"), require = 0)
	private void flintqa$frame(CallbackInfo ci) {
		if (FlintQa.ENABLED) {
			com.flintclient.qa.QaGlPin.frame();
			com.flintclient.qa.QaFrames.frame((Minecraft) (Object) this);
		}
	}
}

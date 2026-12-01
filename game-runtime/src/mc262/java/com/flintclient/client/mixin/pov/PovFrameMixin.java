package com.flintclient.client.mixin.pov;

import com.flintclient.client.clips.pov.platform.Mc263PovViewer;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** POV: the viewer places the recorded players and the camera for the clip time, just before the frame is extracted. */
@Mixin(GameRenderer.class)
abstract class PovFrameMixin {
	@Inject(method = "extract", at = @At("HEAD"))
	private void flint$povFrame(DeltaTracker delta, boolean advance, CallbackInfo ci) {
		Mc263PovViewer.frame();
	}

	// 26.2 and 26.1.2 draw the first-person hand in render() from Minecraft's player: the puppet stays in until then.
	@Inject(method = "render", at = @At("RETURN"))
	private void flint$povFrameEnd(DeltaTracker delta, boolean advance, CallbackInfo ci) {
		Mc263PovViewer.frameEnd();
	}
}

package com.flintclient.legacy.mixin.pov;

import com.flintclient.legacy.pov.PovSession189;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** POV on 1.8.9: while a POV fills the screen the live world isn't drawn behind it (the POV screen draws the clip's world). */
@Mixin(GameRenderer.class)
public abstract class PovGameRendererMixin {
	@Inject(method = "shouldRenderBlockOutline", at = @At("HEAD"), cancellable = true)
	private void flint$povNoOutline(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
		if (PovSession189.drawingPov()) {
			cir.setReturnValue(false);
		}
	}

	@Inject(method = "renderWorld", at = @At("HEAD"), cancellable = true)
	private void flint$povSkipLiveWorld(float tickDelta, long limit, CallbackInfo ci) {
		if (PovSession189.hidesLiveWorld()) {
			ci.cancel();
			return;
		}
		if (!PovSession189.drawingPov()) {
			com.flintclient.legacy.pov.PovRecorder189.lookFrame(tickDelta); // your own POV's camera, frame by frame
		}
	}
}

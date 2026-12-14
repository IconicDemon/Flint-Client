package com.flintclient.client.mixin.pov;

import com.flintclient.client.clips.pov.platform.Mc263PovViewer;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** POV: the viewer's level doesn't tick its entities; the recording places them every frame. */
@Mixin(ClientLevel.class)
abstract class PovLevelMixin {
	@Inject(method = "tickEntities", at = @At("HEAD"), cancellable = true)
	private void flint$povNoTick(CallbackInfo ci) {
		if (Mc263PovViewer.isPovLevel((ClientLevel) (Object) this)) {
			ci.cancel();
		}
	}
}

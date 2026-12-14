package com.flintclient.client.mixin.pov;

import com.flintclient.client.clips.pov.PovViewer;
import net.minecraft.client.gui.components.toasts.ToastManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * POV: no toasts while the viewer is open (advancements, recipes, the system toast, Flint's own notices such as "Clip saved"
 * and Friends'), so none lands in an export or over the replay. The toast layer neither draws nor advances meanwhile: what
 * was queued shows once the viewer is closed.
 */
@Mixin(ToastManager.class)
abstract class PovToastHideMixin {
	@Inject(method = {"update", "extractRenderState"}, at = @At("HEAD"), cancellable = true)
	private void flint$povNoToasts(CallbackInfo ci) {
		if (PovViewer.viewing) {
			ci.cancel();
		}
	}
}

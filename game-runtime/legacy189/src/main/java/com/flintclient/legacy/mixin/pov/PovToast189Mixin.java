package com.flintclient.legacy.mixin.pov;

import com.flintclient.legacy.pov.PovViewer189;
import net.minecraft.client.gui.ToastGui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** POV on 1.8.9: no achievement pop-up while the viewer is open (it never lands in an export or over the replay). */
@Mixin(ToastGui.class)
abstract class PovToast189Mixin {
	@Inject(method = "render", at = @At("HEAD"), cancellable = true)
	private void flint$povNoToast(CallbackInfo ci) {
		if (PovViewer189.viewing()) {
			ci.cancel();
		}
	}
}

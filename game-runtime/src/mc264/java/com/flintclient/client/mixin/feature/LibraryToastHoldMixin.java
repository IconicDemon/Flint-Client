package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.rshift.LibraryToasts;
import net.minecraft.client.gui.components.toasts.ToastManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The in-game Library holds Minecraft's toasts (advancements, recipes, the tutorial's hints) while it is on screen, so none
 * covers its Esc and close in a world: the toast layer neither draws nor advances meanwhile, and what was queued shows once
 * the Library closes ({@link LibraryToasts}).
 */
@Mixin(ToastManager.class)
abstract class LibraryToastHoldMixin {
	@Inject(method = {"update", "extractRenderState"}, at = @At("HEAD"), cancellable = true)
	private void flint$libraryHoldsToasts(CallbackInfo ci) {
		if (LibraryToasts.held()) {
			ci.cancel();
		}
	}
}

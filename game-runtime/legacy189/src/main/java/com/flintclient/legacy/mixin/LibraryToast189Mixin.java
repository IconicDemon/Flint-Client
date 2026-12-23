package com.flintclient.legacy.mixin;

import com.flintclient.client.control.rshift.LibraryToasts;
import net.minecraft.client.gui.ToastGui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 1.8.9's achievement pop-up (and the tutorial's "Press E to open your inventory") waits while the in-game Library is on
 * screen: the game loop draws it after the screen, top right, over the Library's Esc and close. The tutorial hint shows
 * again once the Library closes; an achievement keeps its own clock, so a long visit can outlast it ({@link LibraryToasts}).
 */
@Mixin(ToastGui.class)
abstract class LibraryToast189Mixin {
	@Inject(method = "render", at = @At("HEAD"), cancellable = true)
	private void flint$libraryHoldsToast(CallbackInfo ci) {
		if (LibraryToasts.held()) {
			ci.cancel();
		}
	}
}

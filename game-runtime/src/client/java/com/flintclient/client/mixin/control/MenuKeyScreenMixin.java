package com.flintclient.client.mixin.control;

import com.flintclient.client.compat.McCompat;
import com.flintclient.client.control.ControlCenter;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Every screen about to show, on every line (Minecraft's or 26.2+'s Gui {@code setScreen}): another mod's screen opened right
 * after a Right Shift press in game means that mod answered the key, and Flint steps aside ({@code ControlCenter.screenOpening},
 * {@code feature.MenuKeyYield}). With Flint menu chosen for Right Shift, that screen is kept from opening (cancelled), so
 * Flint's menu stays up.
 */
@Mixin(targets = McCompat.SCREENS_CLASS)
abstract class MenuKeyScreenMixin {
	@Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
	private void flint$menuKeyAnswered(Screen screen, CallbackInfo callback) {
		if (ControlCenter.screenOpening(screen)) {
			callback.cancel();
		}
	}
}

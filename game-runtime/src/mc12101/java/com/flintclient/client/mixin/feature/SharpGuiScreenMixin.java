package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.fx.SharpGuiTarget;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sharp half-step GUI scaling on 1.21.1: after the menu blur (which binds Minecraft's target), back into the GUI's target. */
@Mixin(Screen.class)
abstract class SharpGuiScreenMixin {
	@Inject(method = "renderBlurredBackground", at = @At("RETURN"))
	private void flint$sharpAfterBlur(float delta, CallbackInfo callback) {
		SharpGuiTarget.afterBlur();
	}
}

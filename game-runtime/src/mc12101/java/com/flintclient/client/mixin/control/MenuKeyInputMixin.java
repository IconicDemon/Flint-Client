package com.flintclient.client.mixin.control;

import com.flintclient.client.control.ControlCenter;
import net.minecraft.client.KeyboardHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Every key that goes down, first thing in Minecraft's keyboard handler, as on the newer lines (Minecraft 1.21.1 and 1.19.x
 * pass the key, scancode, action and modifiers on their own): which key was pressed last, for {@code feature.MenuKeyYield}.
 */
@Mixin(value = KeyboardHandler.class, priority = 2000)
abstract class MenuKeyInputMixin {
	@Inject(method = "keyPress", at = @At("HEAD"))
	private void flint$keyDown(long window, int key, int scancode, int action, int modifiers, CallbackInfo callback) {
		if (action == 1) {
			ControlCenter.inputDown(true, key);
		}
	}
}

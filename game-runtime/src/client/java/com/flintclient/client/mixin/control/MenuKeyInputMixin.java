package com.flintclient.client.mixin.control;

import com.flintclient.client.control.ControlCenter;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Every key that goes down, first thing in Minecraft's keyboard handler (before key mappings, screens or other mods' own key
 * handling see it; a key's repeats are left out): which key was pressed last, so a screen another key opens a moment after
 * Right Shift (X in another mod's Shift + X) is never taken for an answer to Right Shift ({@code feature.MenuKeyYield}). A high
 * priority applies this hook after most mods' own at the same place, which puts it ahead of theirs.
 */
@Mixin(value = KeyboardHandler.class, priority = 2000)
abstract class MenuKeyInputMixin {
	@Inject(method = "keyPress", at = @At("HEAD"))
	private void flint$keyDown(long window, int action, KeyEvent event, CallbackInfo callback) {
		if (action == 1) {
			ControlCenter.inputDown(true, event.key());
		}
	}
}

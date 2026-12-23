package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.options.KeyBinding;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Every key and mouse button that goes down, as Minecraft 1.8.9's keyboard and mouse loops hand it to the key bindings first
 * thing ({@code KeyBinding.set}; buttons as negative codes): which one was pressed last, so a screen another key opens a moment
 * after Right Shift (X in another mod's Shift + X) is never taken for an answer to Right Shift ({@code MenuKeyYield}).
 */
@Mixin(value = KeyBinding.class, priority = 2000)
public abstract class MenuKeyInput189Mixin {
	@Inject(method = "set", at = @At("HEAD"))
	private static void flint$down(int code, boolean pressed, CallbackInfo ci) {
		if (pressed) {
			try {
				Flint.inputDown(code);
			} catch (RuntimeException | LinkageError e) {
				// Never in the way of a key.
			}
		}
	}
}

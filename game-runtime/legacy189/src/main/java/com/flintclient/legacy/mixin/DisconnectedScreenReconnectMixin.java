package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import com.flintclient.legacy.mods.Reconnect;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.menu.multiplayer.DisconnectedScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Reconnect: the disconnected screen's Reconnect button under its own, and its countdown. */
@Mixin(DisconnectedScreen.class)
public abstract class DisconnectedScreenReconnectMixin extends Screen {
	@Shadow
	@Final
	private Screen parent;

	@Inject(method = "init", at = @At("TAIL"))
	private void flint$button(CallbackInfo ci) {
		if (!Flint.ready()) {
			return;
		}
		try {
			int below = 0;
			for (ButtonWidget b : buttons) {
				below = Math.max(below, b.y + 20);
			}
			ButtonWidget reconnect = Flint.modules().reconnect.button(this, parent, below);
			if (reconnect != null) {
				buttons.add(reconnect);
			}
		} catch (RuntimeException | LinkageError e) {
			Flint.fault(Flint.modules().reconnect, e);
		}
	}

	@Inject(method = "buttonClicked", at = @At("HEAD"), cancellable = true)
	private void flint$clicked(ButtonWidget button, CallbackInfo ci) {
		if (button.id == Reconnect.BUTTON_ID && Flint.ready()) {
			ci.cancel();
			try {
				Flint.modules().reconnect.pressed();
			} catch (RuntimeException | LinkageError e) {
				Flint.fault(Flint.modules().reconnect, e);
			}
		}
	}

	@Inject(method = "render", at = @At("HEAD"))
	private void flint$countdown(int mouseX, int mouseY, float tickDelta, CallbackInfo ci) {
		if (!Flint.ready()) {
			return;
		}
		try {
			Flint.modules().reconnect.frame(this);
		} catch (RuntimeException | LinkageError e) {
			Flint.fault(Flint.modules().reconnect, e);
		}
	}
}

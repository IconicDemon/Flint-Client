package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.menu.multiplayer.ConnectScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Reconnect: where each server connection goes (every one starts here on 1.8.9). */
@Mixin(ConnectScreen.class)
public abstract class ConnectScreenReconnectMixin {
	@Inject(method = "connect", at = @At("HEAD"))
	private void flint$where(String host, int port, CallbackInfo ci) {
		if (!Flint.ready()) {
			return;
		}
		try {
			Flint.modules().reconnect.connecting(host, port, Minecraft.getInstance().getCurrentServerEntry());
		} catch (RuntimeException | LinkageError e) {
			Flint.fault(Flint.modules().reconnect, e);
		}
	}
}

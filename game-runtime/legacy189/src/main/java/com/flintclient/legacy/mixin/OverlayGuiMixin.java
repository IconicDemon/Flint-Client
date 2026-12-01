package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.gui.GameGui;
import net.minecraft.client.render.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Overlay: the pumpkin blur and the portal swirl skipped when the mod hides them. */
@Mixin(GameGui.class)
public abstract class OverlayGuiMixin {
	@Inject(method = "renderPumpkinOverlay(Lnet/minecraft/client/render/Window;)V", at = @At("HEAD"), cancellable = true)
	private void flint$pumpkin(Window window, CallbackInfo ci) {
		if (Flint.ready() && Flint.modules().overlay.hidePumpkin()) {
			ci.cancel();
		}
	}

	@Inject(method = "renderNauseaOverlay(FLnet/minecraft/client/render/Window;)V", at = @At("HEAD"), cancellable = true)
	private void flint$portal(float amount, Window window, CallbackInfo ci) {
		if (Flint.ready() && Flint.modules().overlay.hidePortal()) {
			ci.cancel();
		}
	}
}

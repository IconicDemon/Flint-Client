package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import com.flintclient.legacy.mods.Overlay;
import net.minecraft.client.render.ItemInHandRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Overlay: the fire overlay lowered or hidden, the underwater tint hidden. */
@Mixin(ItemInHandRenderer.class)
public abstract class OverlayHandMixin {
	@Inject(method = "renderOnFireEffect(F)V", at = @At("HEAD"), cancellable = true)
	private void flint$hideFire(float tickDelta, CallbackInfo ci) {
		if (Flint.ready() && Flint.modules().overlay.fireMode() == 2) {
			ci.cancel();
		}
	}

	/** Each of the two flames' placement: Low moves them down. */
	@ModifyArg(method = "renderOnFireEffect(F)V", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/render/platform/GlStateManager;translatef(FFF)V"), index = 1)
	private float flint$lowFire(float y) {
		return Flint.ready() && Flint.modules().overlay.fireMode() == 1 ? y - Overlay.LOW_FIRE : y;
	}

	@Inject(method = "renderInWaterEffect(F)V", at = @At("HEAD"), cancellable = true)
	private void flint$hideWater(float tickDelta, CallbackInfo ci) {
		if (Flint.ready() && Flint.modules().overlay.hideUnderwater()) {
			ci.cancel();
		}
	}
}

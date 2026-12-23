package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.render.ItemInHandRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Overlay: the fire overlay moved, faded or hidden; the underwater tint hidden. */
@Mixin(ItemInHandRenderer.class)
public abstract class OverlayHandMixin {
	@Inject(method = "renderOnFireEffect(F)V", at = @At("HEAD"), cancellable = true)
	private void flint$hideFire(float tickDelta, CallbackInfo ci) {
		if (Flint.ready() && Flint.modules().overlay.fireHidden()) {
			ci.cancel();
		}
	}

	/** Each of the two flames' placement: Fire height moves them up or down. */
	@ModifyArg(method = "renderOnFireEffect(F)V", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/render/platform/GlStateManager;translatef(FFF)V"), index = 1)
	private float flint$fireHeight(float y) {
		return Flint.ready() ? y + Flint.modules().overlay.fireHeight() : y;
	}

	/** The flames' colour, set once before both are drawn (the later call restores white): Fire opacity fades it. */
	@ModifyArg(method = "renderOnFireEffect(F)V", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/render/platform/GlStateManager;color4f(FFFF)V", ordinal = 0), index = 3)
	private float flint$fireOpacity(float alpha) {
		return Flint.ready() ? Flint.modules().overlay.fireAlpha(alpha) : alpha;
	}

	@Inject(method = "renderInWaterEffect(F)V", at = @At("HEAD"), cancellable = true)
	private void flint$hideWater(float tickDelta, CallbackInfo ci) {
		if (Flint.ready() && Flint.modules().overlay.hideUnderwater()) {
			ci.cancel();
		}
	}
}

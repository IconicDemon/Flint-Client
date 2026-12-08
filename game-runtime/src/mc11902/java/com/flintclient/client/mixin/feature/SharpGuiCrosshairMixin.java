package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.fx.SharpGui119;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.Gui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sharp half-step GUI scales on 1.19.x ({@link SharpGui119}): Minecraft's crosshair inverts the colour behind it, which a
 * separate target can't do, so it is drawn straight onto the window (the HUD drawn so far shrunk there first); the vignette
 * darkens what is behind it, so it is too.
 */
@Mixin(Gui.class)
abstract class SharpGuiCrosshairMixin {
	@Inject(method = "renderCrosshair", at = @At("HEAD"))
	private void flint$sharpCrosshairBegin(PoseStack pose, CallbackInfo callback) {
		SharpGui119.windowBegin();
	}

	@Inject(method = "renderCrosshair", at = @At("RETURN"))
	private void flint$sharpCrosshairEnd(PoseStack pose, CallbackInfo callback) {
		SharpGui119.windowEnd();
	}

	@Inject(method = "renderVignette", at = @At("HEAD"))
	private void flint$sharpVignetteBegin(net.minecraft.world.entity.Entity entity, CallbackInfo callback) {
		SharpGui119.windowBegin();
	}

	@Inject(method = "renderVignette", at = @At("RETURN"))
	private void flint$sharpVignetteEnd(net.minecraft.world.entity.Entity entity, CallbackInfo callback) {
		SharpGui119.windowEnd();
	}
}

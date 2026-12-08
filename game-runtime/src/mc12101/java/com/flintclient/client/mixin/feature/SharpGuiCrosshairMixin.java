package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.fx.SharpGuiTarget;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sharp half-step GUI scaling on 1.21.1: Minecraft's crosshair inverts the colour behind it, so it draws straight onto the
 * window (what the GUI drew before it shrunk there first), then the GUI goes back into the larger target.
 */
@Mixin(Gui.class)
abstract class SharpGuiCrosshairMixin {
	@Inject(method = "renderCrosshair", at = @At("HEAD"))
	private void flint$sharpCrosshairBegin(GuiGraphics graphics, DeltaTracker delta, CallbackInfo callback) {
		SharpGuiTarget.toWindow();
	}

	@Inject(method = "renderCrosshair", at = @At("RETURN"))
	private void flint$sharpCrosshairEnd(GuiGraphics graphics, DeltaTracker delta, CallbackInfo callback) {
		SharpGuiTarget.toTarget();
	}

	// The vignette darkens what is behind it (its blend multiplies the screen): on the larger target's transparent black it would
	// come out opaque black over the whole world.
	@Inject(method = "renderVignette", at = @At("HEAD"))
	private void flint$sharpVignetteBegin(GuiGraphics graphics, net.minecraft.world.entity.Entity entity, CallbackInfo callback) {
		SharpGuiTarget.toWindow();
	}

	@Inject(method = "renderVignette", at = @At("RETURN"))
	private void flint$sharpVignetteEnd(GuiGraphics graphics, net.minecraft.world.entity.Entity entity, CallbackInfo callback) {
		SharpGuiTarget.toTarget();
	}
}

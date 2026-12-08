package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.fx.SharpGuiTarget;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sharp half-step GUI scaling on 1.21.1 ({@link SharpGuiTarget}): the GUI pass, from the GUI projection to the last flush, draws
 * into the larger target; Minecraft's menu blur sees everything drawn under it. Render thread.
 */
@Mixin(GameRenderer.class)
abstract class SharpGuiMixin {
	@Inject(method = "render", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
		target = "Lcom/mojang/blaze3d/systems/RenderSystem;setProjectionMatrix(Lorg/joml/Matrix4f;Lcom/mojang/blaze3d/vertex/VertexSorting;)V"))
	private void flint$sharpBegin(DeltaTracker delta, boolean renderLevel, CallbackInfo callback) {
		SharpGuiTarget.begin();
	}

	@Inject(method = "render", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/client/gui/GuiGraphics;flush()V"))
	private void flint$sharpEnd(DeltaTracker delta, boolean renderLevel, CallbackInfo callback) {
		SharpGuiTarget.end();
	}

	// The nausea overlay adds to what is behind it: drawn onto the window.
	@Inject(method = "renderConfusionOverlay", at = @At("HEAD"))
	private void flint$sharpConfusionBegin(net.minecraft.client.gui.GuiGraphics graphics, float strength, CallbackInfo callback) {
		SharpGuiTarget.toWindow();
	}

	@Inject(method = "renderConfusionOverlay", at = @At("RETURN"))
	private void flint$sharpConfusionEnd(net.minecraft.client.gui.GuiGraphics graphics, float strength, CallbackInfo callback) {
		SharpGuiTarget.toTarget();
	}

	@Inject(method = "processBlurEffect", at = @At("HEAD"))
	private void flint$sharpBeforeBlur(float delta, CallbackInfo callback) {
		SharpGuiTarget.beforeBlur();
	}
}

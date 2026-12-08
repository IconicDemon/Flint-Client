package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.fx.SharpGui119;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sharp half-step GUI scales on 1.19.x ({@link SharpGui119}): the HUD, the overlay and the screen go into the larger target
 * (from the first of them; the nausea warp and the totem before them stay on the window), shrunk onto the window when the
 * frame's GUI is drawn.
 */
@Mixin(GameRenderer.class)
abstract class SharpGuiRenderMixin {
	@Inject(method = "render", at = {
		@At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;render(Lcom/mojang/blaze3d/vertex/PoseStack;F)V"),
		@At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Overlay;render(Lcom/mojang/blaze3d/vertex/PoseStack;IIF)V"),
		@At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;render(Lcom/mojang/blaze3d/vertex/PoseStack;IIF)V")})
	private void flint$sharpGuiBegin(float partialTick, long nanos, boolean renderLevel, CallbackInfo callback) {
		if (!SharpGui119.active()) {
			SharpGui119.begin();
		}
	}

	@Inject(method = "render", at = @At("HEAD"))
	private void flint$sharpGuiStale(float partialTick, long nanos, boolean renderLevel, CallbackInfo callback) {
		SharpGui119.end();
		com.flintclient.client.platform.GuiSharp.newFrame();
	}

	@Inject(method = "render", at = @At("RETURN"))
	private void flint$sharpGuiEnd(float partialTick, long nanos, boolean renderLevel, CallbackInfo callback) {
		SharpGui119.end();
	}
}

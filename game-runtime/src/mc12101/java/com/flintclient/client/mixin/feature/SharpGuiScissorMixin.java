package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.fx.SharpGuiTarget;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

/**
 * Sharp half-step GUI scaling on 1.21.1: a GUI clip drawn into the larger target lands on the target's pixels. Every clip is
 * noted in window pixels ({@link SharpGuiTarget#CLIP}), so a clip still on when the target switches is set again for the new one.
 */
@Mixin(GuiGraphics.class)
abstract class SharpGuiScissorMixin {
	@ModifyArgs(method = "applyScissor", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;enableScissor(IIII)V"))
	private void flint$sharpScissor(Args args) {
		int x = args.get(0);
		int y = args.get(1);
		int w = args.get(2);
		int h = args.get(3);
		SharpGuiTarget.CLIP.set(x, y, w, h);
		if (!SharpGuiTarget.drawingIntoTarget()) {
			return;
		}
		int[] box = SharpGuiTarget.scaledClip(x, y, w, h);
		args.set(0, box[0]);
		args.set(1, box[1]);
		args.set(2, box[2]);
		args.set(3, box[3]);
	}

	@Inject(method = "applyScissor", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;disableScissor()V"))
	private void flint$sharpScissorOff(CallbackInfo callback) {
		SharpGuiTarget.CLIP.clear();
	}
}

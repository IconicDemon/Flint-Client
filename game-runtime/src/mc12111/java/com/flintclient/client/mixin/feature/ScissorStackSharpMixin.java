package com.flintclient.client.mixin.feature;

import com.flintclient.client.platform.GuiSharp;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Sharp half-step GUI scaling ({@link GuiSharp}): every clip pushed while a Flint frame draws is noted, so the batched draws under
 * it (Flint's own) go straight onto the window instead of into the larger target. Only while a frame draws; render thread.
 *
 * <p>1.21.11 and 1.21.10: {@code push} returns the clip it pushed.
 */
@Mixin(targets = "net.minecraft.client.gui.GuiGraphics$ScissorStack")
abstract class ScissorStackSharpMixin {
	@Inject(method = "push", at = @At("RETURN"))
	private void flint$noteFlintClip(ScreenRectangle rect, CallbackInfoReturnable<ScreenRectangle> callback) {
		if (GuiSharp.flintDrawing()) {
			GuiSharp.noteScissor(callback.getReturnValue());
		}
	}
}

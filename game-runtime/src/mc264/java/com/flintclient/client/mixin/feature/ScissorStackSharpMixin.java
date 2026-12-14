package com.flintclient.client.mixin.feature;

import com.flintclient.client.platform.GuiSharp;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sharp half-step GUI scaling ({@link GuiSharp}): every clip pushed while a Flint frame draws is noted, so the batched draws under
 * it (Flint's own) go straight onto the window instead of into the larger target. Only while a frame draws; render thread.
 */
@Mixin(targets = "net.minecraft.client.gui.GuiGraphicsExtractor$ScissorStack")
abstract class ScissorStackSharpMixin {
	@Shadow
	public abstract ScreenRectangle peek();

	@Inject(method = "push", at = @At("TAIL"))
	private void flint$noteFlintClip(ScreenRectangle rect, CallbackInfo callback) {
		if (GuiSharp.flintDrawing()) {
			GuiSharp.noteScissor(peek());
		}
	}
}

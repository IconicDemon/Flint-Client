package com.flintclient.legacy.mixin;

import com.flintclient.legacy.GuiScale189;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.ProgressRenderer;
import net.minecraft.client.render.pipeline.RenderTarget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * The world-loading progress screen at a half-step GUI scale ({@link GuiScale189}): 1.8.9 puts its picture on the window at
 * (GUI size × whole GUI scale), which is the window's size at a whole scale; at 1.5, 2.5 or 3.5 it is drawn at the window's
 * real size instead, so the screen fills the window rather than spilling past it.
 */
@Mixin(ProgressRenderer.class)
abstract class ProgressScaleMixin {
	@Redirect(method = "progressStagePercentage", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/render/pipeline/RenderTarget;draw(II)V"))
	private void flint$drawAtWindowSize(RenderTarget target, int w, int h) {
		if (GuiScale189.fractional() > 0) {
			Minecraft mc = Minecraft.getInstance();
			w = mc.width;
			h = mc.height;
		}
		target.draw(w, h);
	}
}

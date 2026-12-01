package com.flintclient.client.mixin.fx;

import com.flintclient.client.control.fx.ColorGrade;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Color Saturation's grading ({@link ColorGrade}) on Minecraft 1.21.1, once per world frame: right after
 * {@code GameRenderer.renderLevel}, before Minecraft's own post effect and the GUI. require = 0: if another mod takes over that
 * call, the game still starts and the grading simply never runs.
 */
@Mixin(GameRenderer.class)
abstract class ColorGradePassMixin {
	@Inject(method = "render", require = 0, at = @At(value = "INVOKE", shift = At.Shift.AFTER,
		target = "Lnet/minecraft/client/renderer/GameRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;)V"))
	private void flint$colorGrade(DeltaTracker deltaTracker, boolean renderLevel, CallbackInfo callback) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level != null) {
			ColorGrade.afterWorld(mc.getMainRenderTarget());
		}
	}
}

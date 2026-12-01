package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Color Saturation's grading pass on 1.8.9 ({@code mods.ColorSaturation}), once per world frame: in {@code GameRenderer.render},
 * where the profiler switches to {@code "gui"}: after the world, the hand, Minecraft's own post effects and Visual Polish, before
 * the HUD (so it keeps its colours, F1 or not). Only reached on frames that drew a world.
 */
@Mixin(GameRenderer.class)
abstract class ColorGrade189Mixin {
	@Inject(method = "render(FJ)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/profiler/Profiler;swap(Ljava/lang/String;)V", ordinal = 0))
	private void flint$colorGrade(float tickDelta, long nanos, CallbackInfo ci) {
		if (!Flint.ready()) {
			return;
		}
		try {
			Flint.modules().colorSaturation.afterWorld();
		} catch (RuntimeException | LinkageError e) {
			Flint.fault(Flint.modules().colorSaturation, e);
		}
	}
}

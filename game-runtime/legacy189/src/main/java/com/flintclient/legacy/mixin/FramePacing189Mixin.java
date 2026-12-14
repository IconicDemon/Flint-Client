package com.flintclient.legacy.mixin;

import com.flintclient.legacy.perf.FramePacer189;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Visual Polish's Even frame pacing on 1.8.9 ({@link FramePacer189}): the game loop's frame cap wait ({@code Display.sync}) is
 * an even one. The same call on LWJGL 2 and on Pylon (whose {@code Display} stands in at the same name), so both windows pace
 * the same. The cap is unchanged; off (or Visual Polish off), Minecraft's own wait. Wrapped, not redirected, so another mod
 * that wraps the same call still runs.
 */
@Mixin(Minecraft.class)
abstract class FramePacing189Mixin {
	@WrapOperation(method = "runGame", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/Display;sync(I)V", remap = false), require = 0)
	private void flint$evenPacing(int fps, Operation<Void> original) {
		com.flintclient.legacy.mods.VisualPolish polish = com.flintclient.legacy.Flint.ready() ? com.flintclient.legacy.Flint.modules().visualPolish : null;
		if (polish == null || !polish.evenPacing()) {
			original.call(fps);
			return;
		}
		FramePacer189.limit(fps, FramePacer189::pollEvents);
	}
}

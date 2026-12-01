package com.flintclient.legacy.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Dynamic FPS (its 1.8.9 port, in Flint's performance set), when installed: a hovered or unfocused game set to "no
 * limit" (what Flint's launcher writes for those states) draws at the player's own Max Framerate, as when focused, instead of
 * uncapped. Dynamic FPS asks {@code targetFrameRate()} only while the game isn't focused; its "no limit" reads as 260.
 */
@Pseudo
@Mixin(targets = "net.lostluma.dynamic_fps.impl.fabric.DynamicFPSMod", remap = false)
abstract class DynamicFpsTargetMixin {
	@Inject(method = "targetFrameRate()I", at = @At("RETURN"), cancellable = true, require = 0, remap = false)
	private static void flint$visibleTarget(CallbackInfoReturnable<Integer> callback) {
		Minecraft mc = Minecraft.getInstance();
		if (callback.getReturnValueI() == 260 && mc != null && mc.options != null) {
			callback.setReturnValue(mc.options.fpsLimit);
		}
	}
}

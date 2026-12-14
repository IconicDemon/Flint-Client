package com.flintclient.client.mixin.pov;

import com.flintclient.client.clips.pov.platform.Mc263Pov;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** POV: the recorder samples once per client tick (after the world ticked). */
@Mixin(Minecraft.class)
abstract class PovMinecraftMixin {
	@Inject(method = "tick", at = @At("TAIL"))
	private void flint$povTick(CallbackInfo ci) {
		Mc263Pov.tick();
	}
}

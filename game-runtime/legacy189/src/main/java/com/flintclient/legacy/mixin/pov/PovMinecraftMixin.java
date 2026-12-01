package com.flintclient.legacy.mixin.pov;

import com.flintclient.legacy.pov.PovRecorder189;
import com.flintclient.legacy.pov.PovSession189;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** POV on 1.8.9: the recorder's tick, after the game's own (positions are final for the tick then). */
@Mixin(Minecraft.class)
public abstract class PovMinecraftMixin {
	@Inject(method = "tick", at = @At("TAIL"))
	private void flint$povTick(CallbackInfo ci) {
		PovRecorder189.tick((Minecraft) (Object) this);
		PovSession189.tick();
	}
}

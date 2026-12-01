package com.flintclient.legacy.mixin;

import com.flintclient.client.platform.FrameInput;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Flint's screens read their input every frame, after the game's ticks and before the frame is drawn (FrameInput). */
@Mixin(Minecraft.class)
abstract class FrameInputMixin {
	@Inject(method = "runGame", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/sound/system/SoundManager;updateListener(Lnet/minecraft/entity/living/player/PlayerEntity;F)V"))
	private void flint$frameInput(CallbackInfo ci) {
		try {
			FrameInput.frame((Minecraft) (Object) this);
		} catch (RuntimeException | LinkageError e) {
			// the tick reads it as before
		}
	}
}

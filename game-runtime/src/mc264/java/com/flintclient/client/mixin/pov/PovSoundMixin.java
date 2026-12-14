package com.flintclient.client.mixin.pov;

import com.flintclient.client.clips.pov.platform.PovSound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** POV sound: every sound the game starts is heard by the recorder; while the viewer is open only the clip's own play. */
@Mixin(SoundManager.class)
abstract class PovSoundMixin {
	@Inject(method = "play", at = @At("HEAD"), cancellable = true)
	private void flint$povSound(SoundInstance sound, CallbackInfoReturnable<SoundEngine.PlayResult> cir) {
		if (!PovSound.allowSound(sound)) {
			cir.setReturnValue(SoundEngine.PlayResult.NOT_STARTED);
			return;
		}
		PovSound.heard(sound);
	}

	@Inject(method = "playDelayed", at = @At("HEAD"), cancellable = true)
	private void flint$povSoundDelayed(SoundInstance sound, int delay, CallbackInfo ci) {
		if (!PovSound.allowSound(sound)) {
			ci.cancel();
			return;
		}
		PovSound.heard(sound);
	}
}

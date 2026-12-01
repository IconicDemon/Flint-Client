package com.flintclient.legacy.mixin.pov;

import com.flintclient.legacy.pov.PovSound189;
import net.minecraft.client.sound.instance.SoundInstance;
import net.minecraft.client.sound.system.SoundManager;
import net.minecraft.entity.living.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * POV sound on 1.8.9: every sound the game starts is heard by the recorder; while the viewer is open only the clip's own play,
 * and the listener follows the watched player's copy (so the clip is heard from their eyes).
 */
@Mixin(SoundManager.class)
abstract class PovSound189Mixin {
	@Inject(method = "play(Lnet/minecraft/client/sound/instance/SoundInstance;)V", at = @At("HEAD"), cancellable = true)
	private void flint$povSound(SoundInstance sound, CallbackInfo ci) {
		if (!PovSound189.allowSound(sound)) {
			ci.cancel();
			return;
		}
		PovSound189.heard(sound);
	}

	@Inject(method = "play(Lnet/minecraft/client/sound/instance/SoundInstance;I)V", at = @At("HEAD"), cancellable = true)
	private void flint$povSoundDelayed(SoundInstance sound, int delay, CallbackInfo ci) {
		if (!PovSound189.allowSound(sound)) {
			ci.cancel();
		}
	}

	@ModifyVariable(method = "updateListener", at = @At("HEAD"), argsOnly = true)
	private PlayerEntity flint$povListener(PlayerEntity player) {
		return PovSound189.listener(player);
	}
}

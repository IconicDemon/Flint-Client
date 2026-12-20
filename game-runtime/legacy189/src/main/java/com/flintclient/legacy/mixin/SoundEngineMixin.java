package com.flintclient.legacy.mixin;

import com.flintclient.legacy.mods.Subtitles;
import net.minecraft.client.sound.instance.SoundInstance;
import net.minecraft.client.sound.system.SoundEngine;
import net.minecraft.client.sound.system.SoundManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Subtitles' Nearby Sound Activity on 1.8.9: each sound as the engine is asked to play it (delayed ones when their time comes),
 * before its volume checks, so the list shows sounds with the game muted too. Only reads: what plays, and how, is untouched.
 */
@Mixin(SoundEngine.class)
abstract class SoundEngineMixin {
	@Shadow
	@Final
	private SoundManager manager;

	@Inject(method = "play(Lnet/minecraft/client/sound/instance/SoundInstance;)V", at = @At("HEAD"))
	private void flint$heard(SoundInstance sound, CallbackInfo callback) {
		if (sound != null) {
			com.flintclient.legacy.mods.KillSounds.heard(sound);
			Subtitles.heard(sound, manager.get(sound.getLocation()));
		}
	}

	/** Better Sounds: each sound's volume (as it starts and as a moving sound updates) times its category's and its own share. */
	@Inject(method = "getVolume(Lnet/minecraft/client/sound/instance/SoundInstance;Lnet/minecraft/client/sound/Sound;Lnet/minecraft/client/sound/SoundCategory;)F",
		at = @At("RETURN"), cancellable = true)
	private void flint$betterSounds(SoundInstance sound, net.minecraft.client.sound.Sound entry, net.minecraft.client.sound.SoundCategory category,
		org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Float> cir) {
		if (sound == null || !com.flintclient.legacy.Flint.ready()) {
			return;
		}
		com.flintclient.legacy.mods.BetterSounds mod = com.flintclient.legacy.Flint.modules().betterSounds;
		try {
			float k = mod.factor(String.valueOf(sound.getLocation()));
			if (k != 1) {
				cir.setReturnValue(cir.getReturnValueF() * k);
			}
		} catch (RuntimeException | LinkageError e) {
			com.flintclient.legacy.Flint.fault(mod, e);
		}
	}
}

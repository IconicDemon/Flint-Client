package com.flintclient.client.mixin.feature;

import com.flintclient.client.season.music.WinterMusic;
import net.minecraft.client.sounds.MusicManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Winter Music: while Flint's winter music plays in the menus, Minecraft's music manager waits (it would start its own menu
 * music over it). In a world, and off the winter event, it runs exactly as before.
 */
@Mixin(MusicManager.class)
public abstract class WinterMenuMusicMixin {
	@Inject(method = "tick", at = @At("HEAD"), cancellable = true)
	private void flint$winterMusic(CallbackInfo ci) {
		if (WinterMusic.replacesVanilla()) {
			ci.cancel();
		}
	}
}

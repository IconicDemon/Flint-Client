package com.flintclient.legacy.mixin;

import com.flintclient.legacy.WinterMusic189;
import net.minecraft.client.sound.MusicManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Minecraft's menu music waits while Flint's winter music plays in its place (title screen and menus, winter event only). */
@Mixin(MusicManager.class)
public abstract class WinterMusicTicker189Mixin {
	@Inject(method = "tick", at = @At("HEAD"), cancellable = true)
	private void flint$winterMusic(CallbackInfo ci) {
		if (WinterMusic189.replacesVanilla()) {
			ci.cancel();
		}
	}
}

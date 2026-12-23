package com.flintclient.legacy.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Modern key handling (General › Gameplay, 1.8.9 only): after a screen closes, keys still held count as held. */
@Mixin(Minecraft.class)
public abstract class ModernKeys189Mixin {
	@Inject(method = "openScreen", at = @At("TAIL"))
	private void flint$modernKeys(net.minecraft.client.gui.screen.Screen screen, CallbackInfo ci) {
		com.flintclient.legacy.GameplayKeys189.screenClosed((Minecraft) (Object) this);
	}
}

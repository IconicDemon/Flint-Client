package com.flintclient.client.mixin;

import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Minecraft's own title screen printed "Minecraft 1.21.11/Fabric (Modded)" (the loader's name as the version type), which ran
 * into its copyright line on narrow windows (review 12-22, T8). Only the title screen's line reads the version type as the
 * release it is, as on 26.4 ("Minecraft 1.21.11 (Modded)"; "(Modded)" still says the game is modded). The game's version
 * type itself is untouched: the debug screen, crash reports and everything else still say Fabric.
 */
@Mixin(TitleScreen.class)
abstract class TitleVersionTypeMixin {
	@com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "render", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/Minecraft;getVersionType()Ljava/lang/String;"), require = 0)
	private String flint$release(String type) {
		return "Fabric".equalsIgnoreCase(type) ? "release" : type;
	}
}

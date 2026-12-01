package com.flintclient.legacy.mixin;

import com.flintclient.legacy.mods.Skins3dRender;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.game.inventory.SurvivalInventoryScreen;
import net.minecraft.client.render.Window;
import net.minecraft.entity.living.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 3D Skins: the inventory's picture of you (the creative inventory and Flint's Player Model draw it the same way) keeps the flat
 * layers when its skin pixels are smaller than two screen pixels, as on the other lines (Skins3dRender.guiPicture).
 */
@Mixin(SurvivalInventoryScreen.class)
abstract class Skins3dPicture189Mixin {
	@Inject(method = "renderEntity(IIIFFLnet/minecraft/entity/living/LivingEntity;)V", at = @At("HEAD"))
	private static void flint$pictureStart(int x, int y, int size, float mouseX, float mouseY, LivingEntity entity, CallbackInfo ci) {
		Skins3dRender.guiPicture((float) size * new Window(Minecraft.getInstance()).getScale());
	}

	@Inject(method = "renderEntity(IIIFFLnet/minecraft/entity/living/LivingEntity;)V", at = @At("RETURN"))
	private static void flint$pictureEnd(int x, int y, int size, float mouseX, float mouseY, LivingEntity entity, CallbackInfo ci) {
		Skins3dRender.guiPicture(-1);
	}
}

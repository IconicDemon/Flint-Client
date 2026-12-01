package com.flintclient.legacy.mixin;

import com.flintclient.legacy.mods.Skins3dRender;
import net.minecraft.client.render.entity.BlockEntityItemRenderer;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 3D Skins: a player head drawn as an item (held, in a slot, dropped) is a head item, whatever its distance. */
@Mixin(BlockEntityItemRenderer.class)
abstract class Skins3dHeadItem189Mixin {
	@Inject(method = "render(Lnet/minecraft/item/ItemStack;)V", at = @At("HEAD"))
	private void flint$itemStart(ItemStack stack, CallbackInfo ci) {
		Skins3dRender.headItem(true);
	}

	@Inject(method = "render(Lnet/minecraft/item/ItemStack;)V", at = @At("RETURN"))
	private void flint$itemEnd(ItemStack stack, CallbackInfo ci) {
		Skins3dRender.headItem(false);
	}
}

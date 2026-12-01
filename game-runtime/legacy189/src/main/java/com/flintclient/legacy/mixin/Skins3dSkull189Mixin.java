package com.flintclient.legacy.mixin;

import com.flintclient.legacy.mods.Skins3dRender;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.render.block.entity.SkullRenderer;
import net.minecraft.client.render.model.Model;
import net.minecraft.entity.Entity;
import net.minecraft.resource.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 3D Skins' player heads: the skin a skull is drawn with (the last texture it binds), then, while a player head's model is drawn,
 * that skin's voxel hat on its hat part (Skins3dRender.skull decides: placed heads within the detail distance, head items when
 * 3D head items is on), put back right after.
 */
@Mixin(SkullRenderer.class)
abstract class Skins3dSkull189Mixin {
	private static final String RENDER = "render(FFFLnet/minecraft/util/math/Direction;FILcom/mojang/authlib/GameProfile;I)V";

	@WrapOperation(method = RENDER, at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/render/block/entity/SkullRenderer;bindTexture(Lnet/minecraft/resource/Identifier;)V"))
	private void flint$skin(SkullRenderer self, Identifier texture, Operation<Void> original) {
		Skins3dRender.skullTexture(texture);
		original.call(self, texture);
	}

	@WrapOperation(method = RENDER, at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/render/model/Model;render(Lnet/minecraft/entity/Entity;FFFFFF)V"))
	private void flint$voxelHat(Model model, Entity entity, float a, float b, float c, float d, float e, float scale, Operation<Void> original,
		@Local(argsOnly = true, ordinal = 0) float x, @Local(argsOnly = true, ordinal = 1) float y, @Local(argsOnly = true, ordinal = 2) float z,
		@Local(argsOnly = true, ordinal = 0) int type, @Local(argsOnly = true, ordinal = 1) int stage) {
		boolean set = Skins3dRender.skull(model, type, stage, (x + 0.5) * (x + 0.5) + (y + 0.5) * (y + 0.5) + (z + 0.5) * (z + 0.5));
		try {
			original.call(model, entity, a, b, c, d, e, scale);
		} finally {
			if (set) {
				Skins3dRender.skullDone(model);
			}
		}
	}
}

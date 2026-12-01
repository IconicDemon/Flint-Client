package com.flintclient.legacy.mixin;

import com.flintclient.legacy.mods.Skins3dRender;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.platform.GlStateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 3D Skins: an outer-layer part given a voxel mesh (Skins3dRender) calls that display list in place of its own flat box, under
 * its own pose, so it moves, hides and lights as Minecraft's box does. Only at the player model's own scale (a sixteenth), which
 * the mesh is built for; a part without one draws as always (one field read).
 */
@Mixin(ModelPart.class)
abstract class Skins3dModelPart189Mixin implements Skins3dRender.Part {
	@Unique
	private int flint$voxels;

	@Override
	public int flint$voxels() {
		return flint$voxels;
	}

	@Override
	public void flint$voxels(int list) {
		flint$voxels = list;
	}

	@WrapOperation(method = "render(F)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/platform/GlStateManager;callList(I)V"))
	private void flint$voxelList(int list, Operation<Void> original, @Local(argsOnly = true) float scale) {
		int own = flint$voxels;
		original.call(own != 0 && scale == 0.0625F ? own : list);
	}
}

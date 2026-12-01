package com.flintclient.legacy.mixin;

import com.flintclient.legacy.mods.Skins3dRender;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.entity.PlayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 3D Skins: right before a player is drawn, the skin's voxel meshes on its model's outer layers (or Minecraft's flat boxes:
 * Skins3dRender.apply decides), and after it every layer back to its box, so nothing else drawing the same model (the wardrobe,
 * another renderer) inherits them. Your first-person arms the same way, with the first-person sleeves.
 */
@Mixin(PlayerRenderer.class)
abstract class Skins3dPlayerRenderer189Mixin {
	@Inject(method = "render(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;DDDFF)V", at = @At("HEAD"))
	private void flint$voxels(ClientPlayerEntity player, double x, double y, double z, float yaw, float tickDelta, CallbackInfo ci) {
		Skins3dRender.apply(((PlayerRenderer) (Object) this).getModel(), player, x * x + y * y + z * z);
	}

	@Inject(method = "render(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;DDDFF)V", at = @At("RETURN"))
	private void flint$flat(ClientPlayerEntity player, double x, double y, double z, float yaw, float tickDelta, CallbackInfo ci) {
		Skins3dRender.clear(((PlayerRenderer) (Object) this).getModel());
	}

	@Inject(method = "renderRightArm", at = @At("HEAD"))
	private void flint$rightSleeve(ClientPlayerEntity player, CallbackInfo ci) {
		Skins3dRender.firstPerson(((PlayerRenderer) (Object) this).getModel(), player, true);
	}

	@Inject(method = "renderLeftArm", at = @At("HEAD"))
	private void flint$leftSleeve(ClientPlayerEntity player, CallbackInfo ci) {
		Skins3dRender.firstPerson(((PlayerRenderer) (Object) this).getModel(), player, false);
	}

	@Inject(method = {"renderRightArm", "renderLeftArm"}, at = @At("RETURN"))
	private void flint$flatSleeves(ClientPlayerEntity player, CallbackInfo ci) {
		Skins3dRender.clear(((PlayerRenderer) (Object) this).getModel());
	}
}

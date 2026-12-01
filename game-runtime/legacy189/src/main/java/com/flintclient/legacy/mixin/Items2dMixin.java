package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import com.flintclient.legacy.mods.Items2d;
import net.minecraft.client.render.entity.ItemEntityRenderer;
import net.minecraft.client.render.model.block.BakedModel;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.entity.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 2D Items, inside 1.8.9's {@code applyItemBobbing} (the dropped item's place, bob and spin): Sprite turns it to face the camera in
 * place of the spin; both modes then press it flat; One sprite per stack draws one copy.
 */
@Mixin(ItemEntityRenderer.class)
public abstract class Items2dMixin {
	@Unique
	private boolean flint$flat;

	@Inject(method = "applyItemBobbing(Lnet/minecraft/entity/ItemEntity;DDDFLnet/minecraft/client/render/model/block/BakedModel;)I", at = @At("HEAD"))
	private void flint$decide(ItemEntity entity, double x, double y, double z, float tickDelta, BakedModel model,
		CallbackInfoReturnable<Integer> cir) {
		flint$flat = Flint.ready() && model != null && Flint.modules().items2d.flat(model.isGui3d());
	}

	@Redirect(method = "applyItemBobbing(Lnet/minecraft/entity/ItemEntity;DDDFLnet/minecraft/client/render/model/block/BakedModel;)I",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/platform/GlStateManager;rotatef(FFFF)V"))
	private void flint$face(float angle, float x, float y, float z) {
		if (flint$flat && Flint.modules().items2d.sprite()) {
			GlStateManager.rotatef(180.0F - net.minecraft.client.Minecraft.getInstance().getEntityRenderDispatcher().cameraYaw, 0, 1, 0);
		} else {
			GlStateManager.rotatef(angle, x, y, z);
		}
	}

	@Inject(method = "applyItemBobbing(Lnet/minecraft/entity/ItemEntity;DDDFLnet/minecraft/client/render/model/block/BakedModel;)I", at = @At("RETURN"),
		cancellable = true)
	private void flint$press(ItemEntity entity, double x, double y, double z, float tickDelta, BakedModel model,
		CallbackInfoReturnable<Integer> cir) {
		if (!flint$flat) {
			return;
		}
		flint$flat = false;
		GlStateManager.scalef(1.0F, 1.0F, 0.02F);
		Items2d mod = Flint.modules().items2d;
		if (mod.oneSprite.on() && cir.getReturnValueI() > 1) {
			cir.setReturnValue(1);
		}
	}
}

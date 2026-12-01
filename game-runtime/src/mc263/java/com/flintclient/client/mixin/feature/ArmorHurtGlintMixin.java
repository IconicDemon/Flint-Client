package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.Mc263Tools;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Animations' Armor hurt color on 26.3, which draws enchanted armor with its glint in one render type: while the wearer flashes
 * that armor is drawn with the overlay-reading entity cutout (the shared EquipmentOverlayMixin does the same for plain armor),
 * so it goes red too; its glint is back the moment the flash ends.
 */
@Mixin(EquipmentLayerRenderer.class)
abstract class ArmorHurtGlintMixin {
	@WrapOperation(method = "renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;II)V",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/rendertype/RenderTypes;armorCutoutNoCullGlint(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/rendertype/RenderType;"))
	private RenderType flint$hurtArmorGlint(Identifier texture, Operation<RenderType> original) {
		return Mc263Tools.armorHurt() ? RenderTypes.entityCutout(texture) : original.call(texture);
	}
}

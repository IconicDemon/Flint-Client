package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.platform.Mc263ViewModel;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Item Customizer (View Model): the held item is moved where Minecraft starts placing a hand (in view space, before its swing and bob), and
 * rotated and scaled about itself just before it is drawn. The empty hand is placed where its pose starts. Nothing is allocated. Minecraft
 * Minecraft 1.21.11 (as 26.1) draws the held item through ItemInHandRenderer.renderItem (shared with other first-person items), so the hand
 * being drawn is remembered from renderArmWithItem.
 */
@Mixin(ItemInHandRenderer.class)
abstract class FirstPersonItemMixin {
	@Unique
	private static InteractionHand flint$hand = InteractionHand.MAIN_HAND;

	@Inject(method = "renderArmWithItem", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V",
		shift = At.Shift.AFTER))
	private void flint$place(AbstractClientPlayer player, float a, float b, InteractionHand hand, float c, ItemStack stack, float d, PoseStack pose,
		SubmitNodeCollector collector, int light, CallbackInfo callback) {
		flint$hand = hand;
		Mc263ViewModel.place(pose, hand, stack);
	}

	@WrapOperation(method = "renderItem", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/renderer/item/ItemStackRenderState;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;III)V"))
	private void flint$shape(ItemStackRenderState item, PoseStack pose, SubmitNodeCollector collector, int a, int b, int c, Operation<Void> original,
		@Local(argsOnly = true) ItemStack stack, @Local(argsOnly = true) ItemDisplayContext context) {
		if (!context.firstPerson()) {
			original.call(item, pose, collector, a, b, c);
			return;
		}
		InteractionHand hand = flint$hand;
		// Totem: a held totem at its own size. Shield Status: a held shield in its tint.
		float totem = com.flintclient.client.control.platform.Mc263MoreMods.handScale(stack);
		boolean shapes = Mc263ViewModel.shapes();
		// Animations' 1.7 / 1.8 PvP: the old place and blocking pose.
		boolean legacy = com.flintclient.client.control.platform.Mc263LegacyHands.wants(hand, stack);
		int tint = com.flintclient.client.control.platform.Mc263LookMods.beginHeld(stack);
		if (!shapes && !legacy && totem == 1) {
			try {
				original.call(item, pose, collector, a, b, c);
			} finally {
				com.flintclient.client.control.platform.Mc263LookMods.endHeld(tint);
			}
			return;
		}
		pose.pushPose();
		try {
			if (legacy) {
				com.flintclient.client.control.platform.Mc263LegacyHands.apply(pose, hand, stack);
			}
			if (shapes) {
				Mc263ViewModel.shape(pose, hand);
			}
			if (totem != 1) {
				pose.scale(Math.max(0.01F, totem), Math.max(0.01F, totem), Math.max(0.01F, totem));
			}
			original.call(item, pose, collector, a, b, c);
		} finally {
			pose.popPose();
			com.flintclient.client.control.platform.Mc263LookMods.endHeld(tint);
		}
	}

	/** Item Customizer's Rotationless Eat & Drink: food and drinks rise to your mouth without turning. */
	@com.llamalad7.mixinextras.injector.v2.WrapWithCondition(method = "applyEatTransform", at = @At(value = "INVOKE",
		target = "Lcom/mojang/blaze3d/vertex/PoseStack;mulPose(Lorg/joml/Quaternionfc;)V"))
	private boolean flint$eatTurn(PoseStack pose, org.joml.Quaternionfc rotation) {
		return Mc263ViewModel.eatRotation();
	}

	/** Animations' 1.8 sword blocking: no swing is drawn while the sword is held up (1.7 block-hitting keeps it). */
	@org.spongepowered.asm.mixin.injection.ModifyVariable(method = "renderArmWithItem", at = @At("HEAD"), argsOnly = true, ordinal = 2)
	private float flint$legacyAttack(float attack, @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) InteractionHand hand) {
		return com.flintclient.client.control.platform.Mc263LegacyHands.attack(hand, attack);
	}

	/** View Model's Riptide shield fix: during a Riptide spin only the trident's hand spins; the other keeps its pose. */
	@com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "renderArmWithItem", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/player/AbstractClientPlayer;isAutoSpinAttack()Z"))
	private boolean flint$riptide(boolean spinning, @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) ItemStack stack) {
		return com.flintclient.client.control.platform.Mc263ViewModel.spins(spinning, stack);
	}
}

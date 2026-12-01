package com.flintclient.client.mixin.cosmetics;

import com.flintclient.client.compat.state.SubmitNodeCollector;
import com.flintclient.client.cosmetics.platform.CosmeticsLayer;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 1.21.1's player renderer draws the 3D cosmetics layer after Minecraft's own layers ({@link CosmeticsLayer}); what the player
 * wears is read when their model is posed ({@code PlayerModelEmoteMixin}).
 */
@Mixin(PlayerRenderer.class)
abstract class AvatarRendererCosmeticsMixin extends LivingEntityRenderer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
	private AvatarRendererCosmeticsMixin(EntityRendererProvider.Context context, PlayerModel<AbstractClientPlayer> model, float shadow) {
		super(context, model, shadow);
	}

	@Inject(method = "<init>", at = @At("TAIL"))
	private void flint$cosmeticsLayer(EntityRendererProvider.Context context, boolean slim, CallbackInfo callback) {
		addLayer(new CosmeticsLayer((PlayerRenderer) (Object) this));
	}

	/** Your gloves on your first-person arm, right after Minecraft drew it (so only while it shows: CosmeticsLayer.submitHand). */
	@Inject(method = "renderHand", at = @At("TAIL"))
	private void flint$handGloves(PoseStack poseStack, MultiBufferSource buffers, int light, AbstractClientPlayer player, ModelPart arm, ModelPart sleeve,
		CallbackInfo callback) {
		CosmeticsLayer.submitHand(poseStack, new SubmitNodeCollector(buffers), light, arm, arm == getModel().rightArm);
	}
}

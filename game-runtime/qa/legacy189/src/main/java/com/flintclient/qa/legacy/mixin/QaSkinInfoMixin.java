package com.flintclient.qa.legacy.mixin;

import com.flintclient.qa.legacy.QaSkin;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.resource.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The layered test skin ({@link QaSkin}) where Minecraft keeps a player's skin and arm model. */
@Mixin(PlayerInfo.class)
public abstract class QaSkinInfoMixin {
	@Inject(method = "getSkinTexture", at = @At("RETURN"), cancellable = true)
	private void flintqa$skin(CallbackInfoReturnable<Identifier> callback) {
		Identifier skin = QaSkin.skin((PlayerInfo) (Object) this, callback.getReturnValue());
		if (skin != callback.getReturnValue()) {
			callback.setReturnValue(skin);
		}
	}

	@Inject(method = "getModelType", at = @At("RETURN"), cancellable = true)
	private void flintqa$model(CallbackInfoReturnable<String> callback) {
		String model = QaSkin.model(callback.getReturnValue());
		if (!model.equals(callback.getReturnValue())) {
			callback.setReturnValue(model);
		}
	}
}

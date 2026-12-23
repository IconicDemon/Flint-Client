package com.flintclient.qa.mixin;

import com.flintclient.qa.QaTexHazard;
import net.minecraft.client.renderer.texture.AbstractTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** QaTexHazard: a texture giving its GL name up (a released one doing so deletes the name a second time). */
@Mixin(AbstractTexture.class)
abstract class QaTexCloseMixin {
	@Shadow
	protected int id;

	@Inject(method = "releaseId", at = @At("HEAD"))
	private void flintqa$releaseId(CallbackInfo ci) {
		if (QaTexHazard.ON && com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			QaTexHazard.releasing(this, id);
		}
	}
}

package com.flintclient.qa.mixin;

import com.flintclient.qa.QaTexHazard;
import java.util.Map;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** QaTexHazard: the texture a release is about to delete the name of, while it stays registered holding it (1.19.x). */
@Mixin(TextureManager.class)
abstract class QaTexReleaseMixin {
	@Shadow
	@Final
	private Map<ResourceLocation, AbstractTexture> byPath;

	@Inject(method = "release", at = @At("HEAD"))
	private void flintqa$release(ResourceLocation id, CallbackInfo ci) {
		if (!QaTexHazard.ON) {
			return;
		}
		AbstractTexture texture = byPath.get(id);
		if (texture != null && texture != MissingTextureAtlasSprite.getTexture()) {
			int name = ((QaAbstractTextureAccessor) texture).flintqa$id();
			if (name != -1) {
				QaTexHazard.released(texture, id.toString(), name);
			}
		}
	}
}

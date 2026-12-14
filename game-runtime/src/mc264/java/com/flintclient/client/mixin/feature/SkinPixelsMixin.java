package com.flintclient.client.mixin.feature;

import com.flintclient.client.compat.Textures;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.SkinTextureDownloader;
import net.minecraft.core.ClientAsset;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 3D Skins: a downloaded skin's pixels, copied as they go to the GPU (26.4's skin textures keep none on the CPU, 26.3's did), so
 * the outer layer's alpha can be read ({@code Textures.keptPixels}).
 */
@Mixin(SkinTextureDownloader.class)
abstract class SkinPixelsMixin {
	@Inject(method = "registerTextureInManager", at = @At("HEAD"))
	private void flint$keepPixels(ClientAsset.Texture asset, NativeImage image,
		CallbackInfoReturnable<java.util.concurrent.CompletableFuture<ClientAsset.Texture>> callback) {
		try {
			Textures.keepSkin(asset.texturePath(), image);
		} catch (RuntimeException e) {
			// A skin 3D Skins can't read keeps its flat outer layer; the download itself goes on.
		}
	}
}

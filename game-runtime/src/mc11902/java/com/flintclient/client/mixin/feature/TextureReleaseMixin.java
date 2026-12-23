package com.flintclient.client.mixin.feature;

import java.util.Map;
import java.util.Set;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.Tickable;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@code TextureManager.release} on Minecraft 1.19.x as 1.21 does it: the texture leaves the manager and is closed, so its GL
 * name is given up once and forgotten. 1.19.x only deleted the GL name and left the texture registered still holding it: a
 * later draw of that id bound a deleted name, and the next close of that texture (another texture registered under the same
 * id: the menu artwork after a world, say) deleted the name again, by then the driver had handed it to a new texture (a font's
 * glyph page): that texture was gone while still in use, and every frame drawing it bound a deleted name
 * (GL_INVALID_OPERATION, "Texture name does not refer to a texture object", from the second world joined on). Its pixels also
 * stayed in memory for the rest of the session. Minecraft 1.19.x itself never calls release; Flint frees its menu textures with
 * it when a world is joined, as on every line.
 */
@Mixin(TextureManager.class)
abstract class TextureReleaseMixin {
	@Shadow
	@Final
	private Map<ResourceLocation, AbstractTexture> byPath;

	@Shadow
	@Final
	private Set<Tickable> tickableTextures;

	@Inject(method = "release", at = @At("HEAD"), cancellable = true)
	private void flint$release(ResourceLocation id, CallbackInfo ci) {
		ci.cancel();
		AbstractTexture texture = byPath.get(id);
		// As before: nothing registered there, or the shared missing texture (never freed), leaves everything as it is.
		if (texture == null || texture == MissingTextureAtlasSprite.getTexture()) {
			return;
		}
		byPath.remove(id);
		if (texture instanceof Tickable tickable) {
			tickableTextures.remove(tickable);
		}
		try {
			texture.close();
		} catch (Exception e) {
			com.flintclient.client.FlintLog.LOGGER.warn("Failed to close texture {}", id, e);
		}
		// Gives the name up (once) and forgets it: a later getId() makes a new one instead of binding a deleted name.
		texture.releaseId();
	}
}

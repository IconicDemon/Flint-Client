package com.flintclient.client.mixin.fx;

import com.flintclient.client.control.fx.VisualPolish;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Visual Polish's sharp textures ({@link VisualPolish}) on Minecraft before 1.21.10's samplers: the block atlas texture's own
 * anisotropy (OpenGL's GL_TEXTURE_MAX_ANISOTROPY, as OptiFine sets it), set before a frame when it changed or the atlas is a
 * new texture; Minecraft's filter calls never touch it. Sodium draws the terrain with the same texture. Off, it goes back to 1
 * (none). Nothing per frame but a lookup and two compares.
 */
@Mixin(LevelRenderer.class)
abstract class TerrainSamplerMixin {
	@Unique
	private static final int FLINT_MAX_ANISOTROPY = 0x84FE;
	@Unique
	private static final int FLINT_MAX_ANISOTROPY_LIMIT = 0x84FF;
	/** The graphics card's limit (0: not asked yet, 1: no anisotropic filtering). */
	@Unique
	private static float flint$limit;
	/** The atlas texture set last (-1: none) and the anisotropy set on it. */
	@Unique
	private int flint$atlas = -1;
	@Unique
	private int flint$applied = 1;
	/** The mipmap bias set on it (Crisper distance). */
	@Unique
	private float flint$bias;

	@Unique
	private static boolean flint$hooked;

	@Inject(method = "renderLevel", at = @At("HEAD"), require = 0)
	private void flint$terrainAnisotropy(CallbackInfo ci) {
		if (!com.flintclient.client.ModConflicts.openGl()) {
			return; // another mod draws instead of OpenGL (VulkanMod): no GL texture to tune
		}
		if (!flint$hooked) {
			flint$hooked = true;
			com.flintclient.client.FlintLog.LOGGER.info("Flint Visual Polish: terrain hook on");
		}
		int wanted = VisualPolish.anisotropy();
		AbstractTexture atlas = Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS);
		int id = atlas.getId();
		if (id == flint$atlas && wanted == flint$applied && flint$bias == VisualPolish.lodBias()) {
			return;
		}
		if (flint$limit == 0) {
			var caps = org.lwjgl.opengl.GL.getCapabilities();
			flint$limit = caps.GL_EXT_texture_filter_anisotropic || caps.GL_ARB_texture_filter_anisotropic || caps.OpenGL46
				? Math.max(1, GL11.glGetFloat(FLINT_MAX_ANISOTROPY_LIMIT)) : 1;
		}
		flint$atlas = id;
		flint$applied = wanted;
		if (flint$limit >= 2) {
			atlas.bind();
			GL11.glTexParameterf(GL11.GL_TEXTURE_2D, FLINT_MAX_ANISOTROPY, VisualPolish.clamp(wanted, flint$limit));
			com.flintclient.client.FlintLog.LOGGER.info("Flint Visual Polish: block atlas {} anisotropy {} (card limit {})", id, VisualPolish.clamp(wanted, flint$limit), flint$limit);
		}
		// Crisper distance: the atlas's mipmap bias (a sharper texture level a little sooner; 0 puts Minecraft's back).
		float bias = VisualPolish.lodBias();
		if (bias != flint$bias) {
			flint$bias = bias;
			atlas.bind();
			GL11.glTexParameterf(GL11.GL_TEXTURE_2D, org.lwjgl.opengl.GL14.GL_TEXTURE_LOD_BIAS, bias);
			com.flintclient.client.FlintLog.LOGGER.info("Flint Visual Polish: block atlas {} mipmap bias {}", id, bias);
		}
	}
}

package com.flintclient.client.mixin.fx;

import com.flintclient.client.control.fx.VisualPolish;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import java.util.OptionalDouble;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Visual Polish's sharp textures ({@link VisualPolish}) on 26.3: the terrain's sampler (the one Minecraft makes for its own
 * "Texture Filtering: Anisotropic", the same linear filtering with an anisotropy count; Sodium draws the terrain with it too) is
 * set before the frame is drawn. While Visual Polish is on it wins over the Texture Filtering picked in Video Settings; off,
 * Minecraft's own sampler (from that option) comes back on the next frame. Nothing per frame but two compares.
 */
@Mixin(LevelRenderer.class)
abstract class TerrainSamplerMixin {
	@Shadow
	private @Nullable GpuSampler chunkLayerSampler;
	/** The sampler Flint made (null: Minecraft's own is in use) and its anisotropy. */
	@Unique
	private @Nullable GpuSampler flint$sampler;
	@Unique
	private int flint$anisotropy;
	/** The mipmap bias set on Flint's sampler (Crisper distance). */
	@Unique
	private float flint$bias;

	@Unique
	private static boolean flint$hooked;

	@Inject(method = "render", at = @At("HEAD"), require = 0)
	private void flint$terrainSampler(CallbackInfo ci) {
		if (!flint$hooked) {
			flint$hooked = true;
			com.flintclient.client.FlintLog.LOGGER.info("Flint Visual Polish: terrain hook on");
		}
		int wanted = VisualPolish.anisotropy();
		// While Visual Polish is on its sampler wins over the Texture Filtering picked in Video Settings (Minecraft makes its own
		// again when that option changes; this puts Flint's back the next frame). Off: Minecraft's own comes back.
		boolean own = wanted > 1;
		GpuSampler current = chunkLayerSampler;
		if (own) {
			if (current != null && current == flint$sampler && flint$anisotropy == wanted && flint$bias == VisualPolish.lodBias()) {
				return;
			}
			var device = RenderSystem.getDevice();
			int anisotropy = VisualPolish.clamp(wanted, device.getDeviceInfo().limits().maxAnisotropy());
			if (anisotropy <= 1) {
				if (flint$anisotropy != -1) {
					flint$anisotropy = -1;
					com.flintclient.client.FlintLog.LOGGER.info("Flint Visual Polish: this graphics card has no anisotropic filtering");
				}
				return;
			}
			if (current != null) {
				current.close();
			}
			GpuSampler made = device.createSampler(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE, FilterMode.LINEAR, FilterMode.LINEAR,
				anisotropy, OptionalDouble.empty());
			chunkLayerSampler = made;
			flint$sampler = made;
			flint$anisotropy = wanted;
			// Crisper distance: the sampler's mipmap bias (an OpenGL sampler object; on another backend Minecraft's stays).
			float bias = VisualPolish.lodBias();
			flint$bias = bias;
			int samplerId = bias == 0 ? 0 : com.flintclient.client.control.fx.GlHandles.samplerId(made);
			if (samplerId != 0) {
				org.lwjgl.opengl.GL33.glSamplerParameterf(samplerId, org.lwjgl.opengl.GL14.GL_TEXTURE_LOD_BIAS, bias);
			}
			com.flintclient.client.FlintLog.LOGGER.info("Flint Visual Polish: terrain sampler {}x anisotropic", anisotropy);
		} else if (current != null && current == flint$sampler) {
			current.close();
			chunkLayerSampler = null;
			flint$sampler = null;
			com.flintclient.client.FlintLog.LOGGER.info("Flint Visual Polish: Minecraft's own terrain sampler");
		}
	}
}

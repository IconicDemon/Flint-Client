package com.flintclient.client.compat;

import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.texture.TextureHandle;
import org.jspecify.annotations.Nullable;

/**
 * A texture Flint made itself and registers with the texture manager ({@link Textures#register}): its GPU texture, the view
 * it is drawn through and its sampler. 26.4 dropped Minecraft's AbstractTexture for texture handles; this is one, under the
 * name the shared sources use on every line. Closing it frees the texture and its view, never the sampler (shared ones:
 * Minecraft's sampler cache, the capes' own). Render thread.
 */
public abstract class AbstractTexture implements TextureHandle, AutoCloseable {
	protected @Nullable GpuTexture texture;
	protected @Nullable GpuTextureView textureView;
	protected GpuSampler sampler;

	public GpuTexture getTexture() {
		if (texture == null) {
			throw new IllegalStateException("texture not made yet");
		}
		return texture;
	}

	public GpuTextureView getTextureView() {
		if (textureView == null) {
			throw new IllegalStateException("texture not made yet");
		}
		return textureView;
	}

	@Override
	public GpuTextureView textureView() {
		return getTextureView();
	}

	@Override
	public GpuSampler sampler() {
		return sampler;
	}

	@Override
	public void close() {
		if (textureView != null) {
			textureView.close();
			textureView = null;
		}
		if (texture != null) {
			texture.close();
			texture = null;
		}
	}
}

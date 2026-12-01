package com.flintclient.client.clips;

import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.textures.GpuTexture;

/** The main render target's colour texture as a GL name (1.21.11, 1.21.10: GpuTexture backed by GlTexture), 0 when none. */
final class RecapGl {
	private RecapGl() {
	}

	static int colorTexture(RenderTarget target) {
		GpuTexture texture = target.getColorTexture();
		return texture instanceof GlTexture gl ? gl.glId() : 0;
	}
}
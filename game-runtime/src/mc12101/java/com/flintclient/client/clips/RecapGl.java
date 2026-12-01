package com.flintclient.client.clips;

import com.mojang.blaze3d.pipeline.RenderTarget;

/** The main render target's colour texture as a GL name (1.21.1, 1.19.2, 1.19), 0 when none. */
final class RecapGl {
	private RecapGl() {
	}

	static int colorTexture(RenderTarget target) {
		return target.getColorTextureId();
	}
}
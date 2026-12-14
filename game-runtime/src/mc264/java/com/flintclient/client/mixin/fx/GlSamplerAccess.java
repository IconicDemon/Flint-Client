package com.flintclient.client.mixin.fx;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * An OpenGL sampler object's name (Terrain sharpness' LOD bias, HD capes' anisotropy). 26.4 made the class package-private; a
 * sampler is one when it is an instance of this interface.
 */
@Mixin(targets = "com.mojang.renderpearl.backend.opengl.GlSampler")
public interface GlSamplerAccess {
	@Invoker("getId")
	int flint$getId();
}

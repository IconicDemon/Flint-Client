package com.flintclient.client.mixin.fx;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * An OpenGL texture's name, for the passes Flint draws with OpenGL itself (Render quality, Sharp GUI, Clarity, the cape copies).
 * 26.4 made the class package-private; a texture is one when it is an instance of this interface (Vulkan's never are).
 */
@Mixin(targets = "com.mojang.renderpearl.backend.opengl.GlTexture")
public interface GlTextureAccess {
	@Invoker("glId")
	int flint$glId();
}

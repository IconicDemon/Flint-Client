package com.flintclient.client.compat;

/**
 * A texture Flint made itself and registers with the texture manager (a cape's mipmapped texture): Minecraft's own base here.
 * 26.4 dropped that class; its overlay has a texture of Flint's own under this name, so the shared sources name one type.
 */
public abstract class AbstractTexture extends net.minecraft.client.renderer.texture.AbstractTexture {
}

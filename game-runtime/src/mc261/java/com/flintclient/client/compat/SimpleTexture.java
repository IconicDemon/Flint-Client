package com.flintclient.client.compat;

import net.minecraft.resources.Identifier;

/**
 * A texture loaded from a resource (the menu's artwork, decoded ahead): Minecraft's own here. 26.4 dropped the class; its
 * overlay has one of Flint's own with the same constructor and {@code apply}, so the shared sources name one type.
 */
public class SimpleTexture extends net.minecraft.client.renderer.texture.SimpleTexture {
	public SimpleTexture(Identifier id) {
		super(id);
	}
}

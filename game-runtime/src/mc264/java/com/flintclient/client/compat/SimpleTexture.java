package com.flintclient.client.compat;

import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * A texture loaded from a resource whose contents were decoded ahead (the menu's artwork), as 26.3's simple texture was: given
 * to {@link Textures#register}, the texture manager makes it from those contents the first time it is drawn (sampled as its
 * {@code .mcmeta} says) and from the resource again at each resource reload, as Minecraft's own textures are.
 */
public class SimpleTexture {
	final Identifier id;
	@Nullable TextureContents contents;

	public SimpleTexture(Identifier id) {
		this.id = id;
	}

	/** The contents to make it from (handed over: closed once made). */
	public void apply(TextureContents contents) {
		if (this.contents != null) {
			this.contents.close();
		}
		this.contents = contents;
	}
}

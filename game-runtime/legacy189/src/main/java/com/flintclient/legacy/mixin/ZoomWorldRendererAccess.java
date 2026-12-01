package com.flintclient.legacy.mixin;

import net.minecraft.client.render.world.WorldRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Zoom: 1.8.9 works out which chunks are in view again only when the camera moves or turns (or chunks change), not when the
 * field of view widens; Zoom sets this flag when zooming out, so the screen's edges never stay empty sky until the mouse moves.
 */
@Mixin(WorldRenderer.class)
public interface ZoomWorldRendererAccess {
	@Accessor("viewChanged")
	void flint$setViewChanged(boolean changed);
}
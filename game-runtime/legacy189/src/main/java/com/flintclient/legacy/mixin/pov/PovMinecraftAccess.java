package com.flintclient.legacy.mixin.pov;

import net.minecraft.client.Minecraft;
import net.minecraft.client.render.pipeline.RenderTarget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** POV on 1.8.9: the main render target, swapped for the export's own while an offline POV frame is drawn. */
@Mixin(Minecraft.class)
public interface PovMinecraftAccess {
	@Accessor("renderTarget")
	RenderTarget flint$povRenderTarget();

	@Accessor("renderTarget")
	void flint$povSetRenderTarget(RenderTarget target);

	/** The camera entity, set without setCamera (which also drops the post shader). */
	@Accessor("camera")
	net.minecraft.entity.Entity flint$povCamera();

	@Accessor("camera")
	void flint$povSetCamera(net.minecraft.entity.Entity camera);
}

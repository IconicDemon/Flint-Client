package com.flintclient.client.compat;

/**
 * The GUI pipelines the shared sources draw with ({@code GuiGraphicsExtractor.blit}, {@code blitSprite}, {@code fill}), at
 * the names 26.1 to 26.3 gave them; each overlay hands out its line's own (26.4: {@code GuiPipeline}).
 */
public final class RenderPipelines {
	/** Textured, tinted, blended over what is under it. */
	public static final com.mojang.renderpearl.api.pipeline.RenderPipeline GUI_TEXTURED = net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED;
	/** The crosshair: inverts what is under it. */
	public static final com.mojang.renderpearl.api.pipeline.RenderPipeline CROSSHAIR = net.minecraft.client.renderer.RenderPipelines.CROSSHAIR;
	/** A fill that inverts what is under it. */
	public static final com.mojang.renderpearl.api.pipeline.RenderPipeline GUI_INVERT = net.minecraft.client.renderer.RenderPipelines.GUI_INVERT;

	private RenderPipelines() {
	}
}

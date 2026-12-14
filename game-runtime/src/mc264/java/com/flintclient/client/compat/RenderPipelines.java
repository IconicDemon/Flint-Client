package com.flintclient.client.compat;

import net.minecraft.client.gui.GuiPipeline;

/**
 * The GUI pipelines the shared sources draw with ({@code GuiGraphicsExtractor.blit}, {@code blitSprite}, {@code fill}), at
 * the names 26.1 to 26.3 gave them; 26.4 draws the GUI with {@link GuiPipeline}s.
 */
public final class RenderPipelines {
	/** Textured, tinted, blended over what is under it. */
	public static final GuiPipeline GUI_TEXTURED = GuiPipeline.TEXTURED;
	/** The crosshair: inverts what is under it. */
	public static final GuiPipeline CROSSHAIR = GuiPipeline.CROSSHAIR;
	/** A fill that inverts what is under it. */
	public static final GuiPipeline GUI_INVERT = GuiPipeline.INVERT;

	private RenderPipelines() {
	}
}

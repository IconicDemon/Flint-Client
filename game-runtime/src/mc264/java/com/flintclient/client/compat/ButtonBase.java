package com.flintclient.client.compat;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.network.chat.Component;

/**
 * Base for Flint's buttons, which draw with the pointer and frame time handed in, as up to 26.3. 26.4's button hooks take only
 * the graphics (the pointer and frame time are in it): they hand both on to the hooks Flint's buttons have, so a button's
 * drawing and tooltip are the same on every line.
 */
public abstract class ButtonBase extends AbstractButton {
	protected ButtonBase(int x, int y, int width, int height, Component message) {
		super(x, y, width, height, message);
	}

	@Override
	protected final void extractContents(GuiGraphicsExtractor graphics) {
		extractContents(graphics, graphics.mouseX(), graphics.mouseY(), graphics.partialTicks());
	}

	protected abstract void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick);

	@Override
	protected final void extractTooltipForNextRenderPass(GuiGraphicsExtractor graphics) {
		extractTooltipForNextRenderPass(graphics, graphics.mouseX(), graphics.mouseY());
	}

	/** Minecraft's tooltip unless a button draws its own (26.3's hook, with the pointer). */
	protected void extractTooltipForNextRenderPass(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		super.extractTooltipForNextRenderPass(graphics);
	}
}

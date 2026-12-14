package com.flintclient.client.compat;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Base for Flint's screens, which draw with the pointer and frame time handed in, as up to 26.3, and hand {@code super} a
 * pointer of their own (often in menu units). 26.4's screen draws take only the graphics: they hand the graphics' pointer on
 * to the hooks Flint's screens have, and Minecraft's own drawing under them ({@code super}) sees the pointer they pass, set in
 * the graphics for the span of it ({@link Widgets}).
 */
public abstract class ScreenBase extends Screen {
	protected ScreenBase(Component title) {
		super(title);
	}

	@Override
	public final void extractRenderState(GuiGraphicsExtractor graphics) {
		extractRenderState(graphics, graphics.mouseX(), graphics.mouseY(), graphics.partialTicks());
	}

	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		Widgets.withMouse(graphics, mouseX, mouseY, () -> super.extractRenderState(graphics));
	}

	@Override
	public final void extractBackground(GuiGraphicsExtractor graphics) {
		extractBackground(graphics, graphics.mouseX(), graphics.mouseY(), graphics.partialTicks());
	}

	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		Widgets.withMouse(graphics, mouseX, mouseY, () -> super.extractBackground(graphics));
	}
}

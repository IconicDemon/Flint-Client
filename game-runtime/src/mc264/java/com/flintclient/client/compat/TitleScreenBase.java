package com.flintclient.client.compat;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.TitleScreen;

/** Flint's main menu's base: Minecraft's title screen, its draws handing the pointer on as {@link ScreenBase}'s do. */
public abstract class TitleScreenBase extends TitleScreen {
	protected TitleScreenBase(boolean fading) {
		super(fading);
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

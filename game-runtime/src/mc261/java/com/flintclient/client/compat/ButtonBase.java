package com.flintclient.client.compat;

import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.network.chat.Component;

/**
 * Base for Flint's buttons, which draw with the pointer and frame time handed in ({@code extractContents(graphics, mouseX,
 * mouseY, partialTick)}). Up to 26.3 that is Minecraft's own button hook, so here this is Minecraft's button as it is; 26.4
 * keeps the pointer in the graphics, and its ButtonBase hands it on.
 */
public abstract class ButtonBase extends AbstractButton {
	protected ButtonBase(int x, int y, int width, int height, Component message) {
		super(x, y, width, height, message);
	}
}

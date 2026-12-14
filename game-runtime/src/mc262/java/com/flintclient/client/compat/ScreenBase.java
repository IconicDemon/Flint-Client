package com.flintclient.client.compat;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Base for Flint's screens, which draw with the pointer and frame time handed in ({@code extractRenderState(graphics, mouseX,
 * mouseY, partialTick)}, and the same to {@code super}, often with the pointer in menu units). Up to 26.3 that is Minecraft's
 * own screen, so here this is Minecraft's screen as it is; 26.4 keeps the pointer in the graphics, and its ScreenBase hands
 * it on.
 */
public abstract class ScreenBase extends Screen {
	protected ScreenBase(Component title) {
		super(title);
	}
}

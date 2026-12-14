package com.flintclient.client.compat;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;

/**
 * Drawing a Minecraft widget or screen from outside it with a pointer of Flint's choosing (in menu units, or none: -1), and
 * showing or hiding a widget. Up to 26.3 the pointer is an argument and {@code visible} a public field; 26.4 keeps the pointer
 * in the graphics and the field behind {@code setVisible}, and its Widgets does the same there.
 */
public final class Widgets {
	private Widgets() {
	}

	public static void draw(AbstractWidget widget, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		widget.extractRenderState(graphics, mouseX, mouseY, partialTick);
	}

	public static void drawScreen(Screen screen, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		screen.extractRenderState(graphics, mouseX, mouseY, partialTick);
	}

	public static void drawBackground(Screen screen, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		screen.extractBackground(graphics, mouseX, mouseY, partialTick);
	}

	public static void setVisible(AbstractWidget widget, boolean visible) {
		widget.visible = visible;
	}
}

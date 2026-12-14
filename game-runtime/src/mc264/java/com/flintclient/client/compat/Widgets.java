package com.flintclient.client.compat;

import com.flintclient.client.mixin.feature.GuiMouseAccessor;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;

/**
 * Drawing a Minecraft widget or screen from outside it with a pointer of Flint's choosing (in menu units, or none: -1), and
 * showing or hiding a widget. 26.4's widgets and screens read the pointer from the graphics, so it is set there for the span
 * of the draw and put back after: they hover exactly as 26.3's did with the pointer handed in. The frame time is the
 * graphics' own, the same one 26.3 was handed.
 */
public final class Widgets {
	private Widgets() {
	}

	public static void draw(AbstractWidget widget, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		GuiMouseAccessor mouse = (GuiMouseAccessor) graphics;
		int x = mouse.flint$mouseX();
		int y = mouse.flint$mouseY();
		if (x == mouseX && y == mouseY) {
			widget.extractRenderState(graphics);
			return;
		}
		mouse.flint$setMouseX(mouseX);
		mouse.flint$setMouseY(mouseY);
		try {
			widget.extractRenderState(graphics);
		} finally {
			mouse.flint$setMouseX(x);
			mouse.flint$setMouseY(y);
		}
	}

	public static void drawScreen(Screen screen, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		withMouse(graphics, mouseX, mouseY, () -> screen.extractRenderState(graphics));
	}

	public static void drawBackground(Screen screen, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		withMouse(graphics, mouseX, mouseY, () -> screen.extractBackground(graphics));
	}

	public static void setVisible(AbstractWidget widget, boolean visible) {
		widget.setVisible(visible);
	}

	/** Runs {@code draw} with {@code graphics} handing out ({@code mouseX}, {@code mouseY}) as the pointer. */
	static void withMouse(GuiGraphicsExtractor graphics, int mouseX, int mouseY, Runnable draw) {
		GuiMouseAccessor mouse = (GuiMouseAccessor) graphics;
		int x = mouse.flint$mouseX();
		int y = mouse.flint$mouseY();
		if (x == mouseX && y == mouseY) {
			draw.run();
			return;
		}
		mouse.flint$setMouseX(mouseX);
		mouse.flint$setMouseY(mouseY);
		try {
			draw.run();
		} finally {
			mouse.flint$setMouseX(x);
			mouse.flint$setMouseY(y);
		}
	}
}

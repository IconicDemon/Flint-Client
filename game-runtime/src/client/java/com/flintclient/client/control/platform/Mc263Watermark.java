package com.flintclient.client.control.platform;

import com.flintclient.client.FlintLog;
import com.flintclient.client.compat.GameCompat;
import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.mixin.feature.ContainerBoundsAccessor;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.render.Watermark;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

/**
 * The Flint watermark ({@code render.Watermark}) on Minecraft's own screens: the pause menu (Minecraft's, when the player picked
 * it over Flint's pause screen, which has Flint's mark already), the inventory and every container, the connecting screen and the
 * world-loading screen. It keeps clear of the screen's widgets, the container (with room for creative tabs above and below it)
 * and the effects beside it. General › Flint watermark turns it off. A failure turns it off for the session, never the game.
 */
public final class Mc263Watermark {
	/** Room above and below a container for the creative inventory's tabs, GUI units. */
	private static final int TABS = 30;
	private static boolean broken;

	private Mc263Watermark() {
	}

	/** Whether {@code screen} is one of Minecraft's screens that carries the watermark. */
	static boolean wanted(Screen screen) {
		return screen instanceof PauseScreen || screen instanceof AbstractContainerScreen<?> || screen instanceof ConnectScreen
			|| screen instanceof LevelLoadingScreen;
	}

	/** Called once {@code screen} has drawn (its tooltips come later, over everything). */
	public static void draw(Screen screen, GuiGraphicsExtractor graphics) {
		// Every screen just drawn: on the title screen, a step of readying the Right Shift menu out of sight (never throws).
		com.flintclient.client.control.rshift.MenuRehearsal.screenDrawn(screen, Frame.of(graphics));
		if (broken || !wanted(screen)) {
			return;
		}
		try {
			if (!ControlState.settings().gameBool(GameOptions.WATERMARK)) {
				return;
			}
			Watermark.clear();
			Watermark.pointer(GameCompat.mouseX(graphics), GameCompat.mouseY(graphics));
			for (GuiEventListener child : screen.children()) {
				if (child instanceof AbstractWidget widget && GameCompat.visible(widget)) {
					Watermark.avoid(widget.getX(), widget.getY(), widget.getWidth(), widget.getHeight());
				}
			}
			if (screen instanceof AbstractContainerScreen<?> container) {
				ContainerBoundsAccessor bounds = (ContainerBoundsAccessor) container;
				int left = bounds.flint$leftPos();
				int top = bounds.flint$topPos();
				int w = bounds.flint$imageWidth();
				int h = bounds.flint$imageHeight();
				Watermark.avoid(left, top - TABS, w, h + 2 * TABS);
				// Effects are listed beside the container, to its right (or left when there is no room).
				Minecraft mc = Minecraft.getInstance();
				if (mc.player != null && !mc.player.getActiveEffects().isEmpty()) {
					Watermark.avoid(left + w, top, screen.width - left - w, h);
				}
			}
			Watermark.paint(Frame.of(graphics), screen.width, screen.height);
		} catch (RuntimeException | LinkageError e) {
			broken = true;
			FlintLog.LOGGER.warn("Flint: the watermark failed and is off for this session", e);
		}
	}
}

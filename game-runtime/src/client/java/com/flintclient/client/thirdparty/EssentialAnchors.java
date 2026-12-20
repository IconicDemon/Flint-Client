package com.flintclient.client.thirdparty;

import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/**
 * The Minecraft side of {@link EssentialMenus#anchor}: an invisible stand-in of one of Minecraft's own title or pause menu
 * buttons, which Essential finds among a screen's controls by its text and lays its menu out against. Not visible and not
 * active, so Minecraft never draws, focuses (Tab, arrow keys), hovers, presses or narrates it; it does nothing if pressed.
 * Called by reflection from {@link EssentialMenus} (which 1.8.9 shares, without this class). Render thread.
 */
public final class EssentialAnchors {
	private EssentialAnchors() {
	}

	/** A stand-in with the text {@code key} over {@code x, y, width, height} (GUI units). */
	public static Object make(String key, int x, int y, int width, int height) {
		Button button = Button.builder(Component.translatable(key), pressed -> {
		}).bounds(x, y, width, height).build();
		com.flintclient.client.ui.widget.WidgetVisibility.set(button, false);
		button.active = false;
		return button;
	}
}

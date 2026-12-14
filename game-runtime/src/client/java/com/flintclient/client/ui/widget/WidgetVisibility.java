package com.flintclient.client.ui.widget;

import net.minecraft.client.gui.components.AbstractWidget;

/**
 * Shows or hides a Minecraft widget from outside its class. Up to 26.3 a widget's {@code visible} field is public; 26.4 made
 * it protected behind {@code isVisible()}/{@code setVisible(boolean)}: each line's compat classes use its own. Any thread.
 */
public final class WidgetVisibility {
	private WidgetVisibility() {
	}

	public static void set(AbstractWidget widget, boolean visible) {
		com.flintclient.client.compat.Widgets.setVisible(widget, visible);
	}

	public static boolean get(AbstractWidget widget) {
		return com.flintclient.client.compat.GameCompat.visible(widget);
	}
}

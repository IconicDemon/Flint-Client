package com.flintclient.qa.legacy;

import net.minecraft.client.Minecraft;

/**
 * F3 for 1.8.9 tours: 1.8.9 toggles it from its own key event loop, which a tour can't reach, so
 * {@code call com.flintclient.qa.legacy.QaDebugScreen.show true|false} sets the switch F3 sets. Dev-only.
 */
public final class QaDebugScreen {
	private QaDebugScreen() {
	}

	public static void show(String on) {
		Minecraft.getInstance().options.debugEnabled = Boolean.parseBoolean(on);
	}
}

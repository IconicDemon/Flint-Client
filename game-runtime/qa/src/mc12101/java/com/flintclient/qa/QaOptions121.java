package com.flintclient.qa;

import net.minecraft.client.Minecraft;

/** Dev-only QA helper (1.21.1): opens Minecraft's own Options screen (Flint's pause screen has no Options... button). */
public final class QaOptions121 {
	private QaOptions121() {
	}

	public static String open() {
		Minecraft mc = Minecraft.getInstance();
		mc.setScreen(new net.minecraft.client.gui.screens.options.OptionsScreen(null, mc.options));
		return "options open";
	}
}

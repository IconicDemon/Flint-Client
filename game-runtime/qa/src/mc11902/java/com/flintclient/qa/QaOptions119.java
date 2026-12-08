package com.flintclient.qa;

import net.minecraft.client.Minecraft;

/** Dev-only QA helper (1.19.x): opens Minecraft's own Options screen (Flint's pause screen has no Options... button). */
public final class QaOptions119 {
	private QaOptions119() {
	}

	public static String open() {
		Minecraft mc = Minecraft.getInstance();
		mc.setScreen(new net.minecraft.client.gui.screens.OptionsScreen(null, mc.options));
		return "options open";
	}
}

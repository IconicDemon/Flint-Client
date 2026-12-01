package com.flintclient.qa.legacy;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.menu.GameMenuScreen;

/**
 * Dev-only QA helper: opens 1.8.9's pause menu as Escape does in a world ({@code call com.flintclient.qa.legacy.QaPause189.open}),
 * for tours that time opening and closing it (the in-game key step can't: Escape isn't a key binding on 1.8.9).
 */
public final class QaPause189 {
	private QaPause189() {
	}

	public static String open() {
		Minecraft.getInstance().openScreen(new GameMenuScreen());
		return "pause menu";
	}
}

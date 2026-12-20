package com.flintclient.qa;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/**
 * The SDL lines' QaMac (26.3, 26.4): the same tour steps as src/main's, from Minecraft's own window (SDL keeps its full-screen
 * Space itself); the green button is not reachable from here.
 */
public final class QaMac {
	private static long mark;

	private QaMac() {
	}

	public static String mark() {
		mark = System.nanoTime();
		return "mark";
	}

	public static String sample() {
		Minecraft mc = Minecraft.getInstance();
		Window w = mc.getWindow();
		int held = 0;
		for (KeyMapping key : mc.options.keyMappings) {
			if (key.isDown()) {
				held++;
			}
		}
		return "t=" + (System.nanoTime() - mark) / 1_000_000 + "ms fb=" + w.getWidth() + "x" + w.getHeight() + " win=" + w.getScreenWidth() + "x"
			+ w.getScreenHeight() + " exclusive=" + w.isExclusiveFullscreen() + " focused=" + w.isFocused() + " option=" + mc.options.fullscreen().get() + " active=" + mc.isWindowActive()
			+ " grabbed=" + mc.mouseHandler.isMouseGrabbed() + " keysDown=" + held + " screen="
			+ QaNames.simpleName(QaGame.screen(mc) == null ? Void.class : QaGame.screen(mc).getClass());
	}

	/** The pause menu (opened when the game lost focus) closed, as Esc does; any other screen stays. */
	public static String unpause() {
		Minecraft mc = Minecraft.getInstance();
		net.minecraft.client.gui.screens.Screen s = QaGame.screen(mc);
		if (s instanceof net.minecraft.client.gui.screens.PauseScreen) {
			QaGame.setScreen(mc, null);
			return "pause menu closed";
		}
		return "no pause menu (" + (s == null ? "none" : QaNames.simpleName(s.getClass())) + ")";
	}

	public static String away() throws Exception {
		new ProcessBuilder("/usr/bin/open", "-a", "Finder").start().waitFor();
		return "Finder in front";
	}

	public static String back() {
		return "not on the SDL lines";
	}

	public static String green() {
		return "not on the SDL lines";
	}
}

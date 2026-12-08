package com.flintclient.client.ui.screen;

import com.flintclient.client.platform.PauseHost;
import com.flintclient.client.ui.MenuScale;
import com.flintclient.client.ui.widget.MenuScaled;
import com.flintclient.client.ui.widget.MenuToggle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * What Flint adds to Minecraft's own pause menu when the player picked it over Flint's pause screen: the Flint | Vanilla switch
 * at the top right (the main menu's switch, in menu units, so it looks the same), whose Flint half goes back to Flint's pause
 * screen and remembers that. Other mods' pause buttons stay where they are on Minecraft's menu.
 */
public final class VanillaPauseExtras {
	private VanillaPauseExtras() {
	}

	/** The switch for Minecraft's pause menu, placed at its top right. */
	public static MenuScaled build(Screen screen) {
		Minecraft minecraft = Minecraft.getInstance();
		float px = MenuScale.pixels();
		int width = Math.max(1, (int) (com.flintclient.client.platform.Frame.drawWidth() / px));
		int height = Math.max(1, (int) (com.flintclient.client.platform.Frame.drawHeight() / px));
		MenuToggle toggle = new MenuToggle(Component.literal("Pause screen: Vanilla"), Component.literal("Flint"), Component.literal("Vanilla"), true,
			vanilla -> {
				if (!vanilla) {
					MenuToggle.slideTo(false);
					PauseHost.remember(false);
					minecraft.gui.setScreen((Screen) PauseHost.swap(PauseHost.vanillaScreen()));
				}
			});
		toggle.tooltip(Component.literal("Flint Pause Screen"));
		MenuScaled switcher = new MenuScaled(toggle, () -> true);
		MenuGeometry.Box spot = MenuLayout.switchSpot(toggle, width, height);
		switcher.place(width - spot.x() - spot.w(), spot.y(), spot.w(), spot.h());
		toggle.drawScale(spot.scale());
		return switcher;
	}
}

package com.flintclient.client.ui.screen;

import com.flintclient.client.platform.Frame;
import com.flintclient.client.platform.PauseHost;
import com.flintclient.client.ui.widget.MenuScaled;
import com.flintclient.client.ui.widget.MenuToggle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * What Flint adds to Minecraft's own pause menu with the Old UI's pause menu ({@code control.PauseLook}, the 1.0.8 look) when the
 * player picked Minecraft's over Flint's pause screen: the Flint | Vanilla switch at the top right (the main menu's switch, in
 * the title's units and size, so it looks the same), whose Flint half goes back to Flint's pause screen and remembers that.
 * Other mods' pause buttons stay where they are on Minecraft's menu. No tooltip: the two halves say what they do, and a tooltip
 * asked here would only show on the next Flint screen.
 */
public final class VanillaPauseExtras {
	private VanillaPauseExtras() {
	}

	/** The switch for Minecraft's pause menu, placed at its top right. */
	public static MenuScaled build(Screen screen) {
		Minecraft minecraft = Minecraft.getInstance();
		float px = MenuLayout.pixels();
		int width = MenuGeometry.units(Frame.drawWidth(), px);
		int height = MenuGeometry.units(Frame.drawHeight(), px);
		MenuToggle toggle = new MenuToggle(Component.literal("Pause screen: Vanilla"), Component.literal("Flint"), Component.literal("Vanilla"), true,
			vanilla -> {
				if (!vanilla) {
					MenuToggle.slideTo(false);
					PauseHost.remember(false);
					minecraft.gui.setScreen((Screen) PauseHost.swap(PauseHost.vanillaScreen()));
				}
			});
		MenuScaled switcher = new MenuScaled(toggle, () -> true, true, MenuLayout::pixels);
		// The title's switch spot (top left), mirrored to the top right: the pause menu's own buttons stay clear of it.
		MenuGeometry.Box spot = MenuLayout.switchSpot(toggle, width, height);
		switcher.place(width - spot.x() - spot.w(), spot.y(), spot.w(), spot.h());
		toggle.drawScale(spot.scale());
		return switcher;
	}
}

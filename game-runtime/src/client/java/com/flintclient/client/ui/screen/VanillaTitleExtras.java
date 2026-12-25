package com.flintclient.client.ui.screen;

import com.flintclient.client.control.rshift.DailyRewardsScreen;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.ui.widget.MenuScaled;
import com.flintclient.client.ui.widget.MenuToggle;
import com.flintclient.client.ui.widget.RewardsCard;
import com.flintclient.client.ui.widget.WidgetVisibility;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * What Flint adds to Minecraft's own title screen when the player picked it over Flint's menu: the menu switch in the top-left
 * corner (to come back), and the "What's new" and "Daily rewards" cards at the bottom right, above Minecraft's copyright line.
 * Each is drawn in menu units, exactly as on Flint's menu and in the same place ({@link MenuLayout}), so they stay put while
 * the menus blend into each other ({@link MenuBlend}).
 */
public final class VanillaTitleExtras {
	/** Room kept between Minecraft's button column and the cards, in menu units. */
	private static final int CLEAR = 8;
	/** Half the width of Minecraft's title screen buttons, in GUI units. */
	private static final int COLUMN_HALF = 100;

	private VanillaTitleExtras() {
	}

	/** The parts for {@code screen} (Minecraft's title screen, laid out at {@code guiWidth} GUI units wide), placed. */
	public static List<MenuScaled> build(Screen screen, int guiWidth) {
		// 1.9.1 Old UI: the 1.0.8 switch (and its cards), matching the 1.0.8 menu it switches to.
		if (com.flintclient.client.control.LookChoice.isOld(com.flintclient.client.control.LookChoice.Part.TITLE)) {
			return VanillaTitleExtrasOld.build(screen, guiWidth);
		}
		Minecraft minecraft = Minecraft.getInstance();
		BooleanSupplier drawn = () -> !MenuBlend.coveringVanilla() && !MenuBlend.drawingGhost();
		List<MenuScaled> parts = new ArrayList<>();
		float px = MenuLayout.pixels();
		// The title's own unit, as Flint's menu (fit audit 12-22: on the pages' unit the switch changed size between the modes).
		int width = MenuGeometry.units(com.flintclient.client.platform.Frame.drawWidth(), px);
		int height = MenuGeometry.units(com.flintclient.client.platform.Frame.drawHeight(), px);

		MenuToggle toggle = new MenuToggle(Component.translatable("flintclient.menu.choice.open", Component.translatable("flintclient.menu.choice.vanilla")),
			Component.translatable("flintclient.menu.choice.flint"), Component.translatable("flintclient.menu.choice.vanilla"), true, vanilla -> {
				if (!vanilla) {
					MenuBlend.toFlint(screen);
				}
			});
		toggle.tooltip(Component.translatable("flintclient.menu.choice.tooltip"));
		MenuScaled switcher = new MenuScaled(toggle, drawn, true, MenuLayout::pixels);
		MenuGeometry.Box spot = MenuLayout.switchSpot(toggle, width, height);
		switcher.place(spot.x(), spot.y(), spot.w(), spot.h());
		toggle.drawScale(spot.scale());
		parts.add(switcher);

		// Minecraft's own title screen stays Minecraft's (owner 12-20): only the switch back to Flint's menu, no cards (What's new
		// is in Flint's Utilities › About, the daily reward in Flint's top bar).
		return parts;
	}

	/**
	 * At the end of the screen's drawing: the tooltip one of the parts asked for (the switch's), drawn as Flint's menu draws its
	 * own: Flint's size whatever the game's GUI scale is, below the part (review 12-22, N4: it was drawn at the GUI scale, a third
	 * of its size on 1.8.9, beside the switch). Without this it would wait for the next Flint screen and flash there.
	 */
	public static void paintTooltip(net.minecraft.client.gui.GuiGraphicsExtractor graphics) {
		if (com.flintclient.client.control.LookChoice.isOld(com.flintclient.client.control.LookChoice.Part.TITLE)) {
			VanillaTitleExtrasOld.paintTooltip(graphics);
			return;
		}
		float px = MenuLayout.pixels();
		com.flintclient.client.ui.FlintFrame.begin(graphics);
		try {
			TitleTooltip.draw(graphics, MenuGeometry.units(Frame.drawWidth(), px), MenuGeometry.units(Frame.drawHeight(), px), 0, 0, 0, 0, px);
		} finally {
			com.flintclient.client.ui.FlintFrame.end();
		}
	}

	private static MenuLayout.Spot spot(MenuScaled part) {
		return box -> {
			part.place(box.x(), box.y(), box.w(), box.h());
			part.inner().drawScale(box.scale());
			WidgetVisibility.set(part, box.shown());
			part.active = box.shown();
		};
	}
}

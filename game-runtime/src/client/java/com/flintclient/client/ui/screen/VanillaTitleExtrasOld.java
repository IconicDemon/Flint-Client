package com.flintclient.client.ui.screen;

import com.flintclient.client.control.rshift.DailyRewardsScreen;
import com.flintclient.client.module.news.WhatsNew;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.ui.MenuScaleOld;
import com.flintclient.client.ui.widget.MenuScaled;
import com.flintclient.client.ui.widget.MenuToggleOld;
import com.flintclient.client.ui.widget.NewsCardOld;
import com.flintclient.client.ui.widget.RewardsCardOld;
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
 * Each is drawn in menu units, exactly as on Flint's menu and in the same place ({@link MenuLayoutOld}), so they stay put while
 * the menus blend into each other ({@link MenuBlend}).
 */
public final class VanillaTitleExtrasOld {
	/** Room kept between Minecraft's button column and the cards, in menu units. */
	private static final int CLEAR = 8;
	/** Half the width of Minecraft's title screen buttons, in GUI units. */
	private static final int COLUMN_HALF = 100;

	private VanillaTitleExtrasOld() {
	}

	/** The parts for {@code screen} (Minecraft's title screen, laid out at {@code guiWidth} GUI units wide), placed. */
	public static List<MenuScaled> build(Screen screen, int guiWidth) {
		Minecraft minecraft = Minecraft.getInstance();
		BooleanSupplier drawn = () -> !MenuBlend.coveringVanilla() && !MenuBlend.drawingGhost();
		List<MenuScaled> parts = new ArrayList<>();
		float px = MenuScaleOld.pixels();
		int width = Math.max(1, (int) (com.flintclient.client.platform.Frame.drawWidth() / px));
		int height = Math.max(1, (int) (com.flintclient.client.platform.Frame.drawHeight() / px));

		MenuToggleOld toggle = new MenuToggleOld(Component.translatable("flintclient.menu.choice.open", Component.translatable("flintclient.menu.choice.vanilla")),
			Component.translatable("flintclient.menu.choice.flint"), Component.translatable("flintclient.menu.choice.vanilla"), true, vanilla -> {
				if (!vanilla) {
					MenuBlend.toFlint(screen);
				}
			});
		toggle.tooltip(Component.translatable("flintclient.menu.choice.tooltip"));
		MenuScaled switcher = new MenuScaled(toggle, drawn, true, MenuScaleOld::pixels);
		MenuGeometryOld.Box spot = MenuLayoutOld.switchSpot(toggle, width, height);
		switcher.place(spot.x(), spot.y(), spot.w(), spot.h());
		toggle.drawScale(spot.scale());
		parts.add(switcher);

		WhatsNew.Note note = WhatsNew.current();
		MenuScaled news = note == null ? null
			: new MenuScaled(new NewsCardOld(note, () -> minecraft.gui.setScreen(new WhatsNewScreen(screen, note))), drawn, true, MenuScaleOld::pixels);
		MenuScaled rewards = new MenuScaled(new RewardsCardOld(() -> minecraft.gui.setScreen(new DailyRewardsScreen(screen))), drawn, true, MenuScaleOld::pixels);
		// Clear of Minecraft's buttons: their column's right edge, in menu units.
		int columnRight = (int) Math.ceil((guiWidth / 2 + COLUMN_HALF) * Frame.windowGuiRatio() / px) + CLEAR;
		int topBarBottom = spot.bottom();
		MenuLayoutOld.placeCards(news == null ? null : spot(news), spot(rewards), width, height, columnRight, topBarBottom);
		if (news != null) {
			parts.add(news);
		}
		parts.add(rewards);
		return parts;
	}

	/**
	 * At the end of the screen's drawing: the tooltip one of the parts asked for (the switch's), drawn in menu units as Flint's
	 * menu draws it. Without this it would wait for the next Flint screen and flash there.
	 */
	public static void paintTooltip(net.minecraft.client.gui.GuiGraphicsExtractor graphics) {
		float px = MenuScaleOld.pixels();
		Minecraft minecraft = Minecraft.getInstance();
		com.flintclient.client.ui.FlintFrame.begin(graphics);
		com.flintclient.client.render.Canvas frame = com.flintclient.client.render.Canvas.beginAtGuiScale(Frame.of(graphics), px);
		try {
			com.flintclient.client.ui.FlintTooltip.draw(graphics, (int) (com.flintclient.client.platform.Frame.drawWidth() / px), (int) (com.flintclient.client.platform.Frame.drawHeight() / px));
		} finally {
			frame.end();
			com.flintclient.client.ui.FlintFrame.end();
		}
	}

	private static MenuLayoutOld.Spot spot(MenuScaled part) {
		return box -> {
			part.place(box.x(), box.y(), box.w(), box.h());
			part.inner().drawScale(box.scale());
			WidgetVisibility.set(part, box.shown());
			part.active = box.shown();
		};
	}
}

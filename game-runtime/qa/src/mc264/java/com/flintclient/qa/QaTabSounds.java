package com.flintclient.qa;

import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.components.tabs.TabNavigationBar;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.sounds.SoundEvents;

/**
 * 26.4's tab bars and the button click they play (tour steps through {@code call}): counts Minecraft's button click each time
 * the game plays it (its sound listeners hear it before the volume is applied, so the silent QA game counts it too), opens
 * the creative inventory, and clicks a tab of the shown screen's tab bar at its centre, as the mouse does.
 */
public final class QaTabSounds {
	private static final AtomicInteger CLICKS = new AtomicInteger();
	private static boolean listening;

	private QaTabSounds() {
	}

	/** Starts counting the button click from zero. */
	public static String listen() {
		Minecraft mc = Minecraft.getInstance();
		if (!listening) {
			listening = true;
			mc.getSoundManager().addListener((sound, events, range, loaded) -> {
				if (sound.getIdentifier().equals(SoundEvents.UI_BUTTON_CLICK.value().location())) {
					CLICKS.incrementAndGet();
				}
			});
		}
		CLICKS.set(0);
		return "listening";
	}

	/** The clicks heard since {@link #listen}. */
	public static String clicks() {
		return "clicks=" + CLICKS.get();
	}

	/** The creative inventory, as E opens it in creative mode. */
	public static String openCreative() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) {
			return "no player";
		}
		QaGame.setScreen(mc, new CreativeModeInventoryScreen(mc.player, mc.player.connection.enabledFeatures(), mc.options.operatorItemsTab().get()));
		return "opened " + QaGame.screen(mc).getClass().getSimpleName();
	}

	/** Minecraft's Create World screen (its Game / World / More tab bar), from the title screen; Cancel goes back to it. */
	public static String openCreateWorld() {
		Minecraft mc = Minecraft.getInstance();
		Screen back = QaGame.screen(mc);
		net.minecraft.client.gui.screens.worldselection.CreateWorldScreen.openFresh(mc, () -> QaGame.setScreen(mc, back));
		return "opening Create World";
	}

	/** Clicks tab {@code index} (from 0, across the screen's tab bars in order) where the mouse would: "clicked TITLE clicks=N". */
	public static String clickTab(int index) {
		Minecraft mc = Minecraft.getInstance();
		Screen screen = QaGame.screen(mc);
		if (screen == null) {
			return "no screen";
		}
		int seen = 0;
		for (GuiEventListener child : screen.children()) {
			if (!(child instanceof TabNavigationBar bar)) {
				continue;
			}
			for (GuiEventListener tab : bar.children()) {
				if (seen++ != index || !(tab instanceof AbstractWidget button)) {
					continue;
				}
				double x = button.getX() + button.getWidth() / 2.0;
				double y = button.getY() + button.getHeight() / 2.0;
				MouseButtonEvent event = new MouseButtonEvent(x, y, new MouseButtonInfo(QaInput.LEFT, 0));
				int before = CLICKS.get();
				screen.mouseMoved(x, y);
				boolean handled = screen.mouseClicked(event, false);
				screen.mouseReleased(event);
				return "clicked " + screen.getClass().getSimpleName() + " tab '" + button.getMessage().getString() + "' handled=" + handled
					+ " sounds+" + (CLICKS.get() - before) + " clicks=" + CLICKS.get();
			}
		}
		return "no tab " + index + " on " + screen.getClass().getSimpleName() + " (" + seen + " tabs)";
	}
}

package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.MenuBlurScreens;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.VisualMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;

/**
 * Menu Blur on 1.8.9, the shared module's backend. Newer Minecraft has a Menu Background Blur that this mod sets while it is on;
 * 1.8.9 has none, so Flint's own blur (legacy/ui/MenuBlur189, the one behind the Right Shift menu) runs behind Minecraft's screens
 * over the world (pause, inventory, chests, options...) at the Blur amount, and Flint's own menus follow the same amount, as they
 * follow Minecraft's blur on every line. 0, or the mod off, leaves the screens as Minecraft draws them. ScreenBlurMixin asks. The
 * fade-in, the gradient and the menus never blurred are the shared module's ({@code feature/MenuBlurScreens}), as on every line.
 */
public final class MenuBlur extends Module {
	public final Setting.Int amount = integer(VisualMods.MenuBlur.AMOUNT);
	public final Setting.Choice inventories = option(VisualMods.MenuBlur.INVENTORIES);
	private final int[] gradient = new int[2];

	public MenuBlur() {
		super(VisualMods.MenuBlur.ID, "menu_blur");
		reads(VisualMods.MenuBlur.FADE_TIME, VisualMods.MenuBlur.EASING, VisualMods.MenuBlur.GRADIENT, VisualMods.MenuBlur.GRADIENT_TOP,
			VisualMods.MenuBlur.GRADIENT_BOTTOM, VisualMods.MenuBlur.GRADIENT_OPACITY, VisualMods.MenuBlur.EXCLUDED);
	}

	/**
	 * The blur behind a vanilla screen over the world ({@code inventory}: an inventory, chest or shop; {@code pause}: the pause menu)
	 * : the amount (0 to 10), by Blur inventories for an inventory, easing in
	 * after the world was last shown unblurred (over Fade-in time, or 150 ms eased out when that is 0); 0 when off or on the list.
	 * Going from one screen to the next keeps it whole; there's no fade out, so nothing lingers once you're back in the game.
	 */
	public float behindScreens(Object screen, boolean inventory, boolean pause) {
		if (!enabled()) {
			return 0;
		}
		float target = VisualMods.MenuBlur.forScreen(Math.max(0, Math.min(10, amount.value())), inventory, inventories.index());
		if (target <= 0 || excluded(screen, inventory, pause)) {
			return 0;
		}
		return target * MenuBlurScreens.fade(state(), System.currentTimeMillis(), VisualMods.MenuBlur.FADE_IN_MS);
	}

	/** The Gradient's top and bottom colours (ARGB, faded in with the blur) over a screen just blurred, or null for none. */
	public int[] gradient(Object screen, boolean inventory, boolean pause) {
		if (!enabled()) {
			return null;
		}
		ModuleState s = state();
		if (!s.bool(VisualMods.MenuBlur.GRADIENT) || excluded(screen, inventory, pause)
			|| VisualMods.MenuBlur.forScreen(Math.max(0, Math.min(10, amount.value())), inventory, inventories.index()) <= 0) {
			return null;
		}
		float share = MenuBlurScreens.fade(s, System.currentTimeMillis(), VisualMods.MenuBlur.FADE_IN_MS);
		int opacity = s.integer(VisualMods.MenuBlur.GRADIENT_OPACITY);
		gradient[0] = VisualMods.MenuBlur.gradientColor(s.rgb(VisualMods.MenuBlur.GRADIENT_TOP), opacity, share);
		gradient[1] = VisualMods.MenuBlur.gradientColor(s.rgb(VisualMods.MenuBlur.GRADIENT_BOTTOM), opacity, share);
		return ((gradient[0] | gradient[1]) >>> 24) == 0 ? null : gradient;
	}

	private boolean excluded(Object screen, boolean inventory, boolean pause) {
		ModuleState s = state();
		int known = MenuBlurScreens.known(screen, s);
		if (known >= 0) {
			return known == 1;
		}
		return MenuBlurScreens.remember(screen, s, screen.getClass().getSimpleName(), kind(screen), inventory, pause);
	}

	/**
	 * What kind of menu {@code screen} is, in the words the Never blur list uses (1.8.9's menus have no titles, and their class
	 * names are only readable in development).
	 */
	private static String kind(Object screen) {
		if (screen instanceof net.minecraft.client.gui.screen.menu.GameMenuScreen) {
			return "pause menu";
		}
		if (screen instanceof net.minecraft.client.gui.screen.game.ChatScreen) {
			return "chat";
		}
		if (screen instanceof net.minecraft.client.gui.screen.game.inventory.ChestScreen) {
			return "chest";
		}
		if (screen instanceof net.minecraft.client.gui.screen.game.inventory.FurnaceScreen) {
			return "furnace";
		}
		if (screen instanceof net.minecraft.client.gui.screen.game.inventory.CraftingTableScreen) {
			return "crafting table";
		}
		if (screen instanceof net.minecraft.client.gui.screen.game.inventory.AnvilScreen) {
			return "anvil";
		}
		if (screen instanceof net.minecraft.client.gui.screen.game.inventory.BrewingStandScreen) {
			return "brewing stand";
		}
		if (screen instanceof net.minecraft.client.gui.screen.game.inventory.EnchantingTableScreen) {
			return "enchanting table";
		}
		if (screen instanceof net.minecraft.client.gui.screen.game.inventory.HopperScreen) {
			return "hopper";
		}
		if (screen instanceof net.minecraft.client.gui.screen.game.inventory.DispenserScreen) {
			return "dispenser dropper";
		}
		if (screen instanceof net.minecraft.client.gui.screen.game.inventory.BeaconScreen) {
			return "beacon";
		}
		if (screen instanceof net.minecraft.client.gui.screen.game.inventory.VillagerScreen) {
			return "villager trade";
		}
		if (screen instanceof net.minecraft.client.gui.screen.game.inventory.HorseScreen) {
			return "horse";
		}
		if (screen instanceof net.minecraft.client.gui.screen.game.inventory.CreativeInventoryScreen) {
			return "creative";
		}
		if (screen instanceof net.minecraft.client.gui.screen.menu.resourcepacks.ResourcePacksScreen) {
			return "resource packs";
		}
		if (screen instanceof net.minecraft.client.gui.screen.menu.options.OptionsScreen
			|| screen instanceof net.minecraft.client.gui.screen.menu.options.VideoOptionsScreen
			|| screen instanceof net.minecraft.client.gui.screen.menu.options.ControlsOptionsScreen
			|| screen instanceof net.minecraft.client.gui.screen.menu.options.SoundsScreen
			|| screen instanceof net.minecraft.client.gui.screen.menu.options.ChatOptionsScreen
			|| screen instanceof net.minecraft.client.gui.screen.menu.options.LanguageOptionsScreen
			|| screen instanceof net.minecraft.client.gui.screen.menu.options.SkinCustomizationScreen) {
			return "options";
		}
		return "";
	}
}

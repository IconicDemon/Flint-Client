package com.flintclient.client.mixin.v264;

import com.flintclient.client.control.platform.QuietTabs;
import net.minecraft.client.gui.components.tabs.TabManager;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * The creative inventory's tabs are picked without a click. Minecraft 26.4 made them a tab bar, whose manager plays the button
 * click on every tab picked, where 26.3 and earlier picked creative tabs silently: the manager the screen
 * builds its tab bars with is made quiet ({@link QuietTabs}). Other tab bars, the creative screen's other buttons and every
 * other sound are untouched. On a Minecraft whose creative screen builds no such tab bar nothing is injected.
 */
@Mixin(CreativeModeInventoryScreen.class)
abstract class CreativeTabsQuietMixin {
	@ModifyArg(method = "init()V", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/gui/components/tabs/TabNavigationBar;builder(Lnet/minecraft/client/gui/components/tabs/TabManager;IIIILnet/minecraft/client/gui/layouts/LinearLayout$Orientation;)Lnet/minecraft/client/gui/components/tabs/TabNavigationBar$Builder;"),
		index = 0)
	private TabManager flint$quietTabs(TabManager tabs) {
		if (tabs instanceof QuietTabs quiet) {
			quiet.flint$quiet();
		}
		return tabs;
	}
}

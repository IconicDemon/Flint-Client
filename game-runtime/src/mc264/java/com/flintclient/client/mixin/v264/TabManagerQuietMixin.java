package com.flintclient.client.mixin.v264;

import com.flintclient.client.control.platform.QuietTabs;
import net.minecraft.client.gui.components.tabs.TabManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * A tab manager made quiet ({@link QuietTabs}: only the creative inventory's) picks tabs without Minecraft's button click;
 * every other one clicks as Minecraft has it. If a later Minecraft changes {@code setCurrentTab}, nothing is injected and the
 * click is Minecraft's again.
 */
@Mixin(TabManager.class)
abstract class TabManagerQuietMixin implements QuietTabs {
	@Unique
	private boolean flint$quiet;

	@Override
	public void flint$quiet() {
		flint$quiet = true;
	}

	@ModifyVariable(method = "setCurrentTab(Lnet/minecraft/client/gui/components/tabs/Tab;ZZ)V", at = @At("HEAD"), argsOnly = true,
		ordinal = 0)
	private boolean flint$noClick(boolean playSound) {
		return playSound && !flint$quiet;
	}
}

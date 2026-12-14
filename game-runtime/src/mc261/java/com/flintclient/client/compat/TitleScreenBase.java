package com.flintclient.client.compat;

import net.minecraft.client.gui.screens.TitleScreen;

/** Flint's main menu's base: Minecraft's title screen, drawn as {@link ScreenBase} says (here, as it is). */
public abstract class TitleScreenBase extends TitleScreen {
	protected TitleScreenBase(boolean fading) {
		super(fading);
	}
}

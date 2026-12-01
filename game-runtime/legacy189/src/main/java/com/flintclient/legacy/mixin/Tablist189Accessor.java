package com.flintclient.legacy.mixin;

import net.minecraft.client.gui.overlay.PlayerTabOverlay;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The player list's header and footer (Tablist hides them). */
@Mixin(PlayerTabOverlay.class)
public interface Tablist189Accessor {
	@Accessor("header")
	Text flint$header();

	@Accessor("footer")
	Text flint$footer();
}

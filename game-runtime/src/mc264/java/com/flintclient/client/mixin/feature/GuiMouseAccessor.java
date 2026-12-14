package com.flintclient.client.mixin.feature;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The pointer a GUI extractor hands its widgets (26.4: widgets read it from the extractor, no longer as arguments), set for the
 * span of another mod's widget or screen layer Flint draws moved and scaled ({@code McCompat.drawWidgetAt}/{@code drawScreenAt}),
 * so it hovers where the real pointer is in its own units, then put back.
 */
@Mixin(GuiGraphicsExtractor.class)
public interface GuiMouseAccessor {
	@Accessor("mouseX")
	int flint$mouseX();

	@Accessor("mouseY")
	int flint$mouseY();

	@Mutable
	@Accessor("mouseX")
	void flint$setMouseX(int x);

	@Mutable
	@Accessor("mouseY")
	void flint$setMouseY(int y);
}

package com.flintclient.client.mixin.feature;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A container screen's place and size, for the Flint watermark to keep clear of it ({@code control.platform.Mc263Watermark}). */
@Mixin(AbstractContainerScreen.class)
public interface ContainerBoundsAccessor {
	@Accessor("leftPos")
	int flint$leftPos();

	@Accessor("topPos")
	int flint$topPos();

	@Accessor("imageWidth")
	int flint$imageWidth();

	@Accessor("imageHeight")
	int flint$imageHeight();
}

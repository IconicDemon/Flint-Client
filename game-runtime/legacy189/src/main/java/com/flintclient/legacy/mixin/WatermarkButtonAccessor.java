package com.flintclient.legacy.mixin;

import net.minecraft.client.gui.widget.ButtonWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A 1.8.9 button's size, for the Flint watermark to keep clear of it ({@code Watermark189}). */
@Mixin(ButtonWidget.class)
public interface WatermarkButtonAccessor {
	@Accessor("width")
	int flint$width();

	@Accessor("height")
	int flint$height();
}

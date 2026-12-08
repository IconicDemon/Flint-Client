package com.flintclient.client.mixin.feature;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** One batched GUI draw's pipeline and clip, for sharp half-step GUI scaling ({@link GuiRendererSharpMixin}). */
@Mixin(targets = "net.minecraft.client.gui.render.GuiRenderer$Draw")
public interface GuiDrawSharpAccessor {
	@Accessor("pipeline")
	RenderPipeline flint$pipeline();

	@Accessor("scissorArea")
	ScreenRectangle flint$scissor();
}

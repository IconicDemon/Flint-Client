package com.flintclient.client.mixin.feature;

import com.flintclient.client.render.GuiFade;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fading pictures in Flint's menus ({@link GuiFade}): an item is drawn as a quad from the item atlas in white (-1); one noted as
 * fading takes its layer's alpha there instead (premultiplied, as that quad is drawn). The table is cleared after each GUI frame.
 */
@Mixin(GuiRenderer.class)
abstract class GuiFadeRendererMixin {
	@ModifyConstant(method = "submitBlitFromItemAtlas", constant = @Constant(intValue = -1))
	private int flint$fadeItemQuad(int white, @Local(argsOnly = true) GuiItemRenderState item) {
		// The first item quad through here proves the hook is in: pictures fade from then on (until then they wait for their layer).
		GuiFade.wire();
		return GuiFade.color(item, white);
	}

	@Inject(method = "render", at = @At("RETURN"))
	private void flint$fadeFrameDone(CallbackInfo callback) {
		GuiFade.reset();
	}
}

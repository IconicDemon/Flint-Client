package com.flintclient.client.mixin.feature;

import com.flintclient.client.render.GuiFade;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Fading pictures in Flint's menus ({@link GuiFade}): a picture-in-picture model (the player, a cosmetic) is drawn into its own
 * target and then onto the GUI as one quad in white (-1); one noted as fading takes its layer's alpha there (premultiplied).
 */
@Mixin(PictureInPictureRenderer.class)
abstract class GuiFadePictureMixin {
	@ModifyConstant(method = "blitTexture", constant = @Constant(intValue = -1))
	private int flint$fadePictureQuad(int white, @Local(argsOnly = true) PictureInPictureRenderState state) {
		return GuiFade.color(state, white);
	}
}

package com.flintclient.client.mixin.feature;

import com.flintclient.client.render.GuiFade;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fading pictures in Flint's menus ({@link GuiFade}): each item and picture-in-picture model (the player) submitted while a Flint
 * layer fades is noted with that layer's alpha, for its quad to take later in the frame (GuiFadeRendererMixin, GuiFadePictureMixin).
 */
@Mixin(GuiRenderState.class)
abstract class GuiFadeStateMixin {
	@Inject(method = "addItem", at = @At("HEAD"))
	private void flint$fadeItem(GuiItemRenderState state, CallbackInfo callback) {
		GuiFade.submitted(state);
	}

	@Inject(method = "addPicturesInPictureState", at = @At("HEAD"))
	private void flint$fadePicture(PictureInPictureRenderState state, CallbackInfo callback) {
		GuiFade.submitted(state);
	}
}

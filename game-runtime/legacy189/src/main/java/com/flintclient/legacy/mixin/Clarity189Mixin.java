package com.flintclient.legacy.mixin;

import com.flintclient.legacy.mods.ClarityGl189;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.pipeline.RenderTarget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Visual Polish's Clarity on 1.8.9 ({@link ClarityGl189}): the finished world (and hand) sharpened, before the HUD is drawn. */
@Mixin(GameRenderer.class)
abstract class Clarity189Mixin {
	/** Render quality: the world into the larger target ({@code mods.SuperSample189}). */
	@Inject(method = "render(FJ)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/GameRenderer;renderWorld(FJ)V"))
	private void flint$renderQuality(float tickDelta, long nanos, CallbackInfo ci) {
		com.flintclient.legacy.mods.SuperSample189.begin();
	}

	@Inject(method = "render(FJ)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/GameRenderer;renderWorld(FJ)V", shift = At.Shift.AFTER))
	private void flint$clarity(float tickDelta, long nanos, CallbackInfo ci) {
		try {
			if (!com.flintclient.legacy.Flint.ready()) {
				return;
			}
			float amount = com.flintclient.legacy.Flint.modules().visualPolish.clarityAmount();
			boolean aa = com.flintclient.legacy.Flint.modules().visualPolish.antiAliasing();
			if (amount <= 0 && !aa) {
				return;
			}
			// On 1.8.9 Clarity sharpens the world where it was drawn: with Render quality, the larger target (still the game's
			// render target here), before it is shrunk into the frame.
			RenderTarget target = Minecraft.getInstance().getRenderTarget();
			if (target != null) {
				ClarityGl189.apply(amount, aa, target.colorTextureId, target.width, target.height);
			}
		} finally {
			// Render quality: the larger world shrunk into the frame.
			com.flintclient.legacy.mods.SuperSample189.end();
		}
	}
}

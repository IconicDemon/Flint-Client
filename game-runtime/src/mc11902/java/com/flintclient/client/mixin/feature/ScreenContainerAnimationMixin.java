package com.flintclient.client.mixin.feature;

import com.flintclient.client.compat.gui.ModelView;
import com.flintclient.client.control.platform.Mc263Features;
import com.flintclient.client.control.platform.Mc263Inventory;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Inventory's open and close animations (Minecraft 1.19.2): the container moves after the background, around everything
 * else the screen draws. A 1.19.2 container screen draws its background itself, first thing in its render; the container
 * moves on the model-view pose (compat.gui.ModelView), which its items are drawn through, and moves back once the screen is
 * drawn (mixin.feature.ScreenContainerFrameMixin, which also hands it the pointer on the moving container).
 *
 * <p>Menu Blur on 1.19.2 and 1.19: these have no menu blur of their own (1.20.5 added it), so a menu over the world blurs what
 * is behind it with the same blur pass the Right Shift menu uses here (control/fx/PanelBlur: Minecraft's blur post effect), at
 * the strength Menu Blur gives (its fade-in and Never blur list included), just before Minecraft darkens it; Menu Blur's
 * Gradient goes over that darkening. Flint's own screens blur themselves.
 */
@Mixin(Screen.class)
abstract class ScreenContainerAnimationMixin {
	@Inject(method = "renderBackground(Lcom/mojang/blaze3d/vertex/PoseStack;I)V", at = @At("HEAD"))
	private void flint$menuBlur(PoseStack pose, int offset, CallbackInfo callback) {
		Minecraft mc = Minecraft.getInstance();
		Screen screen = (Screen) (Object) this;
		if (mc.level == null || screen.getClass().getName().startsWith("com.flintclient.")
			|| com.flintclient.client.control.ControlState.menuBlurOverride() >= 0) {
			return;
		}
		int amount = Mc263Features.menuBlur(0);
		if (amount > 0) {
			com.flintclient.client.control.fx.PanelBlur.blur(mc, amount, mc.getFrameTime());
		}
	}

	@Inject(method = "renderBackground(Lcom/mojang/blaze3d/vertex/PoseStack;)V", at = @At("RETURN"))
	private void flint$containerMoves(PoseStack pose, CallbackInfo callback) {
		Screen screen = (Screen) (Object) this;
		if (Minecraft.getInstance().level != null) {
			int[] gradient = Mc263Features.menuBlurGradient(screen);
			if (gradient != null) {
				ModelView.graphics().fillGradient(0, 0, screen.width, screen.height, gradient[0], gradient[1]);
			}
		}
		if ((Object) this instanceof AbstractContainerScreen<?>) {
			Mc263Inventory.animationBegin(ModelView.graphics(), (Screen) (Object) this);
			if (Mc263Inventory.moving()) {
				ModelView.apply();
			}
		}
	}
}

package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import java.util.List;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.render.TextRenderer;
import org.lwjgl.input.Mouse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Scrollable Tooltips: every screen tooltip (items' too) drawn moved and scaled, and the mouse wheel offered to the tooltip
 * showing before the screen gets it.
 */
@Mixin(Screen.class)
public abstract class ScreenTooltipMixin {
	@Shadow
	public int width;
	@Shadow
	public int height;
	@Shadow
	protected TextRenderer textRenderer;

	@Unique
	private boolean flint$tooltipPushed;

	@Inject(method = "renderTooltip(Ljava/util/List;II)V", at = @At("HEAD"))
	private void flint$placeTooltip(List<String> lines, int x, int y, CallbackInfo ci) {
		flint$tooltipPushed = false;
		if (!Flint.ready()) {
			return;
		}
		try {
			flint$tooltipPushed = Flint.modules().scrollableTooltips.begin(lines, x, y, width, height, textRenderer);
		} catch (RuntimeException | LinkageError e) {
			Flint.fault(Flint.modules().scrollableTooltips, e);
		}
	}

	@Inject(method = "renderTooltip(Ljava/util/List;II)V", at = @At("RETURN"))
	private void flint$endTooltip(List<String> lines, int x, int y, CallbackInfo ci) {
		if (flint$tooltipPushed) {
			flint$tooltipPushed = false;
			Flint.modules().scrollableTooltips.end();
		}
	}

	@Redirect(method = "handleInputs", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screen/Screen;handleMouse()V"))
	private void flint$wheel(Screen screen) {
		try {
			int wheel = Mouse.getEventButton() == -1 ? Mouse.getEventDWheel() : 0;
			if (wheel != 0 && Flint.ready() && Flint.modules().scrollableTooltips.wheel(Integer.signum(wheel))) {
				return;
			}
		} catch (RuntimeException | LinkageError e) {
			if (Flint.ready()) {
				Flint.fault(Flint.modules().scrollableTooltips, e);
			}
		}
		screen.handleMouse();
	}
}

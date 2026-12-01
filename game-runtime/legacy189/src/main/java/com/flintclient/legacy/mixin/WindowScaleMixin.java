package com.flintclient.legacy.mixin;

import com.flintclient.legacy.GuiScale189;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.Window;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The GUI Scale module on 1.8.9 ({@link GuiScale189}): 1.8.9's scaled resolution ({@code Window}, built wherever Minecraft needs
 * the GUI size) is refitted to the module's scale once Minecraft's own whole-number pass has run. The exact size in GUI units
 * ({@code pixels / scale}) is what the HUD and screen projection span ({@code GameRenderer.setupGuiState}), the rounded-up
 * size is what screens and the HUD lay out in, and the whole field is the nearest whole scale at or above it. With the module
 * off (or the game still starting) nothing changes.
 */
@Mixin(Window.class)
abstract class WindowScaleMixin {
	@Shadow
	@Final
	@Mutable
	private double scaledWidth;
	@Shadow
	@Final
	@Mutable
	private double scaledHeight;
	@Shadow
	private int width;
	@Shadow
	private int height;
	@Shadow
	private int scale;

	@Inject(method = "<init>(Lnet/minecraft/client/Minecraft;)V", at = @At("RETURN"))
	private void flint$moduleScale(Minecraft mc, CallbackInfo ci) {
		double s = GuiScale189.active(mc.width, mc.height);
		if (s <= 0) {
			return;
		}
		scale = GuiScale189.wholeField(s);
		scaledWidth = GuiScale189.units(mc.width, s);
		scaledHeight = GuiScale189.units(mc.height, s);
		width = GuiScale189.unitsCeil(mc.width, s);
		height = GuiScale189.unitsCeil(mc.height, s);
	}
}

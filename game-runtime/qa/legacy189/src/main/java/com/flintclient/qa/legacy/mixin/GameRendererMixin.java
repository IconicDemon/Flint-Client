package com.flintclient.qa.legacy.mixin;

import com.flintclient.qa.legacy.FlintQa;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.GameRenderer;
import org.lwjgl.input.Mouse;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Counts and times frames (for the fps and frames steps) and hands an open screen QA's pointer instead of the real mouse while a tour moves it. */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
	@Shadow
	@Final
	private Minecraft minecraft;

	@Inject(method = "render(FJ)V", at = @At("HEAD"))
	private void flintqa$countFrame(float tickDelta, long startTime, CallbackInfo ci) {
		FlintQa.frames++;
		com.flintclient.qa.legacy.LegacyFrames.frame();
		FlintQa.turnFrame(minecraft);
		com.flintclient.qa.legacy.QaHiRate189.frame(minecraft);
		com.flintclient.qa.legacy.QaFocus189.frame(minecraft);
		com.flintclient.qa.legacy.QaFreelook189.frame(minecraft);
	}

	@Redirect(method = "render(FJ)V", at = @At(value = "INVOKE", target = "Lorg/lwjgl/input/Mouse;getX()I", remap = false))
	private int flintqa$mouseX() {
		return FlintQa.ENABLED && FlintQa.mouseX >= 0 ? FlintQa.mouseX : Mouse.getX();
	}

	@Redirect(method = "render(FJ)V", at = @At(value = "INVOKE", target = "Lorg/lwjgl/input/Mouse;getY()I", remap = false))
	private int flintqa$mouseY() {
		// LWJGL counts from the bottom of the window.
		return FlintQa.ENABLED && FlintQa.mouseY >= 0 ? minecraft.height - 1 - FlintQa.mouseY : Mouse.getY();
	}

	/** QaFeel189: the hidden window counts as active for the one frame a QA mouse movement is applied in. */
	@Redirect(method = "render(FJ)V", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/Display;isActive()Z", remap = false), require = 0)
	private boolean flintqa$feelActive() {
		return com.flintclient.qa.legacy.QaHiRate189.running() || com.flintclient.qa.legacy.QaFreelook189.running()
			|| com.flintclient.qa.legacy.QaFeel189.active(org.lwjgl.opengl.Display.isActive());
	}

	/** QaFeel189: the QA mouse movement, right after Minecraft read the real one. */
	@Inject(method = "render(FJ)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Mouse;tick()V", shift = At.Shift.AFTER), require = 0)
	private void flintqa$feelMouse(float tickDelta, long startTime, CallbackInfo ci) {
		com.flintclient.qa.legacy.QaFeel189.afterMouseTick(minecraft);
		com.flintclient.qa.legacy.QaFreelook189.afterMouseTick(minecraft);
	}

	@Inject(method = "render(FJ)V", at = @At("TAIL"), require = 0)
	private void flintqa$feelResult(float tickDelta, long startTime, CallbackInfo ci) {
		com.flintclient.qa.legacy.QaFeel189.afterRender(minecraft);
	}
}

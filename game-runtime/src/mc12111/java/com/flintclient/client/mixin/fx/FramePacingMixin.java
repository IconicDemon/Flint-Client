package com.flintclient.client.mixin.fx;

import com.flintclient.client.control.fx.VisualPolish;
import com.flintclient.client.perf.FramePacer;
import com.mojang.blaze3d.systems.RenderSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Visual Polish's even frame pacing ({@link FramePacer}): Minecraft's frame cap waits the way 26.1 and newer wait, instead of
 * in {@code glfwWaitEventsTimeout} on whole milliseconds. The cap (Max Framerate, Dynamic FPS's) is unchanged. Off: Minecraft's
 * own wait. Input made during the wait reaches the next frame, as with Minecraft's wait.
 */
@Mixin(RenderSystem.class)
abstract class FramePacingMixin {
	@Inject(method = "limitDisplayFPS", at = @At("HEAD"), cancellable = true, require = 0)
	private static void flint$evenPacing(int fps, CallbackInfo ci) {
		if (VisualPolish.pacing()) {
			// The events that came in while it waited are handed over now, as Minecraft's own wait does (FramePacer).
			// The coarse wait is Minecraft's own glfwWaitEventsTimeout, so input is handled as it arrives, not after the wait.
			FramePacer.limit(fps, org.lwjgl.glfw.GLFW::glfwPollEvents, nanos -> org.lwjgl.glfw.GLFW.glfwWaitEventsTimeout(nanos / 1e9));
			ci.cancel();
		}
	}
}

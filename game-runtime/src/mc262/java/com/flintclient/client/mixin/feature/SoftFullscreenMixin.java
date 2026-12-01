package com.flintclient.client.mixin.feature;

import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 26.2: the game window is made without GLFW's soft fullscreen (Minecraft asks for it while its Exclusive Fullscreen is off), so
 * the window can still go to real exclusive fullscreen at a Fullscreen Resolution the player picks; Flint's borderless window
 * stands in for soft fullscreen at the screen's own resolution (FullscreenWindowMixin), and the framebuffer keeps every row
 * (Minecraft takes one off a soft fullscreen window: WindowSoftScreenMixin).
 */
@Mixin(Minecraft.class)
abstract class SoftFullscreenMixin {
	/** GLFW_SOFT_FULLSCREEN (GLFW 3.5). */
	@Unique
	private static final int SOFT_FULLSCREEN = 0x00020010;

	@Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwWindowHint(II)V", remap = false))
	private void flint$noSoftFullscreen(int hint, int value) {
		GLFW.glfwWindowHint(hint, hint == SOFT_FULLSCREEN ? GLFW.GLFW_FALSE : value);
	}
}

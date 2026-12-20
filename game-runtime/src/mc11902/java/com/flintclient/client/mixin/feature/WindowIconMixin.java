package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.WindowIcon;
import com.mojang.blaze3d.platform.Window;
import java.io.IOException;
import java.io.InputStream;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * The game window's icon is Flint's flame ({@link WindowIcon}) on Windows and Linux: Minecraft's own setIcon takes Flint's
 * 16 and 32 px pictures instead of the grass block's and sets them on its GLFW window as it always does. Without them (macOS,
 * a missing picture, -Dflint.windowIcon=false) Minecraft's icons are used.
 */
@Mixin(Window.class)
abstract class WindowIconMixin {
	@ModifyVariable(method = "setIcon(Ljava/io/InputStream;Ljava/io/InputStream;)V", at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private InputStream flint$small(InputStream vanilla) {
		return flint$flintIcon(vanilla, 16);
	}

	@ModifyVariable(method = "setIcon(Ljava/io/InputStream;Ljava/io/InputStream;)V", at = @At("HEAD"), argsOnly = true, ordinal = 1)
	private InputStream flint$large(InputStream vanilla) {
		return flint$flintIcon(vanilla, 32);
	}

	private static InputStream flint$flintIcon(InputStream vanilla, int size) {
		InputStream flint = WindowIcon.wanted() ? WindowIcon.stream(size) : null;
		if (flint == null) {
			return vanilla;
		}
		try {
			vanilla.close();
		} catch (IOException | RuntimeException ignored) {
			// Minecraft's picture isn't read; a stream that won't close is left as it is.
		}
		return flint;
	}
}

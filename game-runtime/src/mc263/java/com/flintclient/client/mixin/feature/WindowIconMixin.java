package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.WindowIcon;
import com.flintclient.client.control.WindowIconWin32;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.IconSet;
import com.mojang.blaze3d.platform.Window;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.packs.PackMetadataResources;
import net.minecraft.server.packs.resources.IoSupplier;
import org.lwjgl.sdl.SDLProperties;
import org.lwjgl.sdl.SDLVideo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The game window's icon is Flint's flame ({@link WindowIcon}) on Windows and Linux: Minecraft's own setIcon takes Flint's
 * pictures instead of the grass block and sets them on its SDL window as it always does. On Windows the window's class gets
 * the flame too ({@link WindowIconWin32}), as SDL gives it Java's coffee cup. Without the pictures (macOS, a missing one,
 * -Dflint.windowIcon=false) Minecraft's icons are used and nothing else changes.
 */
@Mixin(Window.class)
abstract class WindowIconMixin {
	@Shadow
	@Final
	private long handle;

	@Unique
	private boolean flint$flame;

	@WrapOperation(method = "setIcon(Lnet/minecraft/server/packs/PackMetadataResources;Lcom/mojang/blaze3d/platform/IconSet;)V",
		at = @At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/platform/IconSet;getStandardIcons(Lnet/minecraft/server/packs/PackMetadataResources;)Ljava/util/List;"))
	private List<IoSupplier<InputStream>> flint$flintIcon(IconSet set, PackMetadataResources pack,
		Operation<List<IoSupplier<InputStream>>> original) {
		List<byte[]> pngs = WindowIcon.wanted() ? WindowIcon.pngs() : List.of();
		if (pngs.isEmpty()) {
			return original.call(set, pack);
		}
		List<IoSupplier<InputStream>> icons = new ArrayList<>(pngs.size());
		for (byte[] png : pngs) {
			icons.add(() -> new ByteArrayInputStream(png));
		}
		flint$flame = true;
		return icons;
	}

	@Inject(method = "setIcon(Lnet/minecraft/server/packs/PackMetadataResources;Lcom/mojang/blaze3d/platform/IconSet;)V", at = @At("TAIL"))
	private void flint$classIcon(PackMetadataResources pack, IconSet set, CallbackInfo callback) {
		if (flint$flame && System.getProperty("os.name", "").startsWith("Windows")) {
			try {
				WindowIconWin32.applyToClass(SDLProperties.SDL_GetPointerProperty(SDLVideo.SDL_GetWindowProperties(handle),
					SDLVideo.SDL_PROP_WINDOW_WIN32_HWND_POINTER, 0L));
			} catch (RuntimeException | LinkageError e) {
				// The window keeps the icons SDL set.
			}
		}
	}
}

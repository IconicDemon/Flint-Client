package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.WindowIcon;
import com.flintclient.client.control.WindowIconWin32;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.IconSet;
import com.mojang.blaze3d.platform.Window;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.packs.PackMetadataResources;
import net.minecraft.server.packs.resources.IoSupplier;
import org.jspecify.annotations.Nullable;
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
 * The game window keeps Minecraft's own icon ({@link WindowIcon}); on Windows its SDL window class gets it too. SDL gives the
 * class Java's coffee cup (javaw.exe's icon), which Windows can show on the taskbar, so the PNGs Minecraft's setIcon reads
 * ({@code IconSet.getStandardIcons}) are read once here and handed back to it as the same bytes, and once Minecraft has set its
 * window icon they go on the class as well ({@link WindowIconWin32}). Other systems: Minecraft's setIcon exactly as it is.
 */
@Mixin(Window.class)
abstract class WindowIconMixin {
	@Shadow
	@Final
	private long handle;

	@Unique
	private @Nullable List<byte[]> flint$icons;

	@WrapOperation(method = "setIcon(Lnet/minecraft/server/packs/PackMetadataResources;Lcom/mojang/blaze3d/platform/IconSet;)V",
		at = @At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/platform/IconSet;getStandardIcons(Lnet/minecraft/server/packs/PackMetadataResources;)Ljava/util/List;"))
	private List<IoSupplier<InputStream>> flint$readIcons(IconSet set, PackMetadataResources pack,
		Operation<List<IoSupplier<InputStream>>> original) {
		List<IoSupplier<InputStream>> icons = original.call(set, pack);
		if (!WindowIcon.classIconWanted() || icons == null || icons.isEmpty()) {
			return icons;
		}
		List<byte[]> pngs = new ArrayList<>(icons.size());
		List<IoSupplier<InputStream>> same = new ArrayList<>(icons.size());
		try {
			for (IoSupplier<InputStream> icon : icons) {
				byte[] png;
				try (InputStream in = icon.get()) {
					png = in.readAllBytes();
				}
				pngs.add(png);
				same.add(() -> new ByteArrayInputStream(png));
			}
		} catch (IOException | RuntimeException e) {
			// Minecraft reads its pictures itself, as without Flint; the class keeps SDL's icon.
			return icons;
		}
		flint$icons = pngs;
		return same;
	}

	@Inject(method = "setIcon(Lnet/minecraft/server/packs/PackMetadataResources;Lcom/mojang/blaze3d/platform/IconSet;)V", at = @At("TAIL"))
	private void flint$classIcon(PackMetadataResources pack, IconSet set, CallbackInfo callback) {
		List<byte[]> pngs = flint$icons;
		flint$icons = null;
		if (pngs == null) {
			return;
		}
		try {
			WindowIconWin32.applyToClass(SDLProperties.SDL_GetPointerProperty(SDLVideo.SDL_GetWindowProperties(handle),
				SDLVideo.SDL_PROP_WINDOW_WIN32_HWND_POINTER, 0L), pngs);
		} catch (RuntimeException | LinkageError e) {
			// The class keeps the icon SDL gave it.
		}
	}
}

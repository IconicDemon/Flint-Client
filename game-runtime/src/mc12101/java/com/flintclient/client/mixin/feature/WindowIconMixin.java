package com.flintclient.client.mixin.feature;

import com.flintclient.client.control.WindowIcon;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.IconSet;
import com.mojang.blaze3d.platform.Window;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.IoSupplier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The game window's icon is Flint's flame ({@link WindowIcon}) on Windows and Linux: Minecraft's own setIcon takes Flint's
 * pictures instead of the grass block and sets them on its GLFW window as it always does. Without them (macOS, a missing
 * picture, -Dflint.windowIcon=false) Minecraft's icons are used.
 */
@Mixin(Window.class)
abstract class WindowIconMixin {
	@WrapOperation(method = "setIcon(Lnet/minecraft/server/packs/PackResources;Lcom/mojang/blaze3d/platform/IconSet;)V",
		at = @At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/platform/IconSet;getStandardIcons(Lnet/minecraft/server/packs/PackResources;)Ljava/util/List;"))
	private List<IoSupplier<InputStream>> flint$flintIcon(IconSet set, PackResources pack,
		Operation<List<IoSupplier<InputStream>>> original) {
		List<byte[]> pngs = WindowIcon.wanted() ? WindowIcon.pngs() : List.of();
		if (pngs.isEmpty()) {
			return original.call(set, pack);
		}
		List<IoSupplier<InputStream>> icons = new ArrayList<>(pngs.size());
		for (byte[] png : pngs) {
			icons.add(() -> new ByteArrayInputStream(png));
		}
		return icons;
	}
}

package com.flintclient.legacy.mixin;

import com.flintclient.client.control.WindowIcon;
import java.io.IOException;
import java.io.InputStream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resource.pack.BuiltInResourcePack;
import net.minecraft.resource.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * The game window's icon is Flint's flame ({@link WindowIcon}) on Windows and Linux: Minecraft's initIcon reads Flint's 16 and
 * 32 px pictures instead of the grass block's and hands them to LWJGL's Display as it always does (it skips macOS itself).
 * Without them (a missing picture, -Dflint.windowIcon=false) Minecraft's icons are read.
 */
@Mixin(Minecraft.class)
public abstract class WindowIcon189Mixin {
	@Redirect(method = "initIcon", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/resource/pack/BuiltInResourcePack;getAsset(Lnet/minecraft/resource/Identifier;)Ljava/io/InputStream;"))
	private InputStream flint$flintIcon(BuiltInResourcePack pack, Identifier id) throws IOException {
		String name = String.valueOf(id);
		int size = name.endsWith("icon_16x16.png") ? 16 : name.endsWith("icon_32x32.png") ? 32 : 0;
		InputStream flint = size > 0 && WindowIcon.wanted() ? WindowIcon.stream(size) : null;
		return flint != null ? flint : pack.getAsset(id);
	}
}

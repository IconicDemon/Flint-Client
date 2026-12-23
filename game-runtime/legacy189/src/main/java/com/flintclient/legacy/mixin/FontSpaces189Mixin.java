package com.flintclient.legacy.mixin;

import net.minecraft.client.render.TextRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Minecraft 1.8.9's font has no glyph for the no-break spaces that newer Java puts in its date and time formats (the narrow one,
 * U+202F, between the time and "AM" in the world list: "1:20 AM" drew as "1:20[box]AM"; U+00A0 in some locales' numbers). They
 * are drawn and measured as a plain space, the same width, so nothing else moves. One compare per glyph: no cost to speak of.
 */
@Mixin(TextRenderer.class)
abstract class FontSpaces189Mixin {
	@ModifyVariable(method = "drawGlyph(CZ)F", at = @At("HEAD"), argsOnly = true, require = 0)
	private char flint$drawSpace(char c) {
		return flint$plain(c);
	}

	@ModifyVariable(method = "getWidth(C)I", at = @At("HEAD"), argsOnly = true, require = 0)
	private char flint$measureSpace(char c) {
		return flint$plain(c);
	}

	private static char flint$plain(char c) {
		return c == '\u202F' || c == '\u00A0' || c == '\u2007' ? ' ' : c;
	}
}

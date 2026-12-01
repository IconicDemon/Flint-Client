package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.gui.GameGui;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Titles: 1.8.9 draws the title and then the subtitle with the two {@code draw(String, float, float, int, boolean)} calls in
 * {@code GameGui.render}; each goes through the mod (unchanged while it is off). New titles and action bar messages (the server's,
 * which arrive as text; Flint's own notices use the plain-string call) are offered to the mod for printing.
 */
@Mixin(GameGui.class)
public abstract class TitlesMixin {
	/** The action bar: 1.8.9's first {@code draw(String, int, int, int)} in render, on a pose at the bar's centre. */
	@Redirect(method = "render", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/render/TextRenderer;draw(Ljava/lang/String;III)I", ordinal = 0))
	private int flint$actionBar(TextRenderer font, String text, int x, int y, int color) {
		return Flint.ready() ? Flint.modules().titles.drawActionBar(font, text, x, y, color) : font.draw(text, x, y, color);
	}

	@Redirect(method = "render", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/render/TextRenderer;draw(Ljava/lang/String;FFIZ)I", ordinal = 0))
	private int flint$title(TextRenderer font, String text, float x, float y, int color, boolean shadow) {
		return Flint.ready() ? Flint.modules().titles.draw(font, text, x, y, color, shadow, false) : font.draw(text, x, y, color, shadow);
	}

	@Redirect(method = "render", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/render/TextRenderer;draw(Ljava/lang/String;FFIZ)I", ordinal = 1))
	private int flint$subtitle(TextRenderer font, String text, float x, float y, int color, boolean shadow) {
		return Flint.ready() ? Flint.modules().titles.draw(font, text, x, y, color, shadow, true) : font.draw(text, x, y, color, shadow);
	}

	@Inject(method = "setTitles(Ljava/lang/String;Ljava/lang/String;III)V", at = @At("HEAD"))
	private void flint$printTitles(String title, String subtitle, int fadeIn, int stay, int fadeOut, CallbackInfo ci) {
		if (Flint.ready() && Flint.modules().titles.enabled()) {
			if (title != null) {
				Flint.modules().titles.title(title, false);
			}
			if (subtitle != null) {
				Flint.modules().titles.title(subtitle, true);
			}
		}
	}

	@Inject(method = "setOverlayMessage(Lnet/minecraft/text/Text;Z)V", at = @At("HEAD"))
	private void flint$printActionbar(Text message, boolean tinted, CallbackInfo ci) {
		if (Flint.ready() && Flint.modules().titles.enabled() && message != null) {
			Flint.modules().titles.actionbar(message.getString());
		}
	}
}

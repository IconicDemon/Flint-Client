package com.flintclient.legacy.mixin;

import com.flintclient.client.mc.GuiGraphicsExtractor;
import com.flintclient.client.mc.MouseButtonEvent;
import com.flintclient.client.ui.screen.FlintTitleScreen;
import com.flintclient.client.ui.screen.MenuBlend;
import com.flintclient.client.ui.screen.VanillaTitleExtras;
import com.flintclient.client.ui.widget.MenuScaled;
import com.flintclient.client.ui.widget.MinecraftSplash;
import java.util.List;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.menu.TitleScreen;
import org.apache.logging.log4j.LogManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Minecraft 1.8.9's own title screen, when the player chose it over Flint's main menu (the menu switch, or General › Vanilla
 * Main Menu), as on every line: Flint's menu switch in its top-left corner, to come back, and the "What's new" and "Daily
 * rewards" cards at the bottom right ({@link VanillaTitleExtras}), each exactly as on Flint's menu; and while the player changes
 * menus, Flint's menu dissolving over it ({@link MenuBlend}). Only the exact vanilla class gets them, and only while Flint's menu
 * can run.
 */
@Mixin(TitleScreen.class)
public abstract class TitleScreenMixin extends Screen {
	@Unique
	private List<MenuScaled> flint$extras = List.of();
	/** Minecraft's splash line, picked when its screen is made. */
	@Shadow
	private String splashText;

	@Inject(method = "init", at = @At("TAIL"))
	private void flint$addExtras(CallbackInfo ci) {
		flint$extras = List.of();
		if (((Object) this).getClass() != TitleScreen.class || !FlintTitleScreen.fits() || com.flintclient.client.mc.Screen.titleBroken()
			|| com.flintclient.client.ui.screen.ExternalButtons.probing()) {
			return;
		}
		// One splash line across the menu switch (lead 12-22): opened by the switch from Flint's menu, this screen shows Flint's
		// line; opened any other way, Flint's menu takes this screen's line for when the player switches.
		if (MenuBlend.openingVanilla()) {
			String line = MinecraftSplash.line();
			if (line != null) {
				splashText = line;
			}
		} else {
			MinecraftSplash.adopt(splashText);
		}
		int font = com.flintclient.client.mc.Screen.minecraftFont();
		try {
			flint$extras = VanillaTitleExtras.build(this, width);
		} catch (RuntimeException | LinkageError e) {
			LogManager.getLogger("Flint").warn("Flint: couldn't add Flint's menu switch and cards to Minecraft's title screen", e);
		} finally {
			com.flintclient.client.render.PixelFace.end(font);
		}
	}

	/** Minecraft's words' opacity this frame when they are faded through the window copy ({@code MenuVeil189}); -1: not faded. */
	@Unique
	private float flint$words = -1.0F;

	/**
	 * Right after Minecraft's panorama and its gradients, before its words: Flint's artwork crossing with it while the menus blend
	 * (MenuBlend), then a copy of the window so far, laid back over the words at the end to fade them on the switch's timeline.
	 * While Minecraft's words show nothing, the rest of its drawing is skipped and the end of it done here.
	 */
	@Inject(method = "render", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/render/texture/TextureManager;bind(Lnet/minecraft/resource/Identifier;)V", ordinal = 0), cancellable = true)
	private void flint$underWords(int mouseX, int mouseY, float tickDelta, CallbackInfo ci) {
		flint$words = -1.0F;
		if (flint$extras.isEmpty()) {
			return;
		}
		int font = com.flintclient.client.mc.Screen.minecraftFont();
		boolean skip;
		float words;
		try {
			skip = MenuBlend.underVanillaWords(GuiGraphicsExtractor.get(), this);
			words = MenuBlend.vanillaWords(this);
		} catch (RuntimeException | LinkageError e) {
			flint$extras = List.of();
			LogManager.getLogger("Flint").warn("Flint: the main menu blend stopped", e);
			return;
		} finally {
			com.flintclient.client.render.PixelFace.end(font);
			com.flintclient.legacy.ui.MenuVeil189.titleState();
		}
		if (skip) {
			flint$paintExtras(mouseX, mouseY, tickDelta, ci);
			ci.cancel();
			return;
		}
		if (words >= 0.0F && words < 1.0F && com.flintclient.legacy.ui.MenuVeil189.keep()) {
			flint$words = words;
			com.flintclient.legacy.ui.MenuVeil189.titleState();
		}
	}

	@Inject(method = "render", at = @At("TAIL"))
	private void flint$paintExtras(int mouseX, int mouseY, float tickDelta, CallbackInfo ci) {
		if (flint$words >= 0.0F) {
			com.flintclient.legacy.ui.MenuVeil189.veil(1.0F - flint$words);
			flint$words = -1.0F;
		}
		if (flint$extras.isEmpty()) {
			return;
		}
		int font = com.flintclient.client.mc.Screen.minecraftFont();
		try {
			GuiGraphicsExtractor graphics = GuiGraphicsExtractor.get();
			MenuBlend.paintOverVanilla(graphics, flint$extras, mouseX, mouseY, tickDelta);
			if (!MenuBlend.drawingGhost()) {
				VanillaTitleExtras.paintTooltip(graphics);
			}
		} catch (RuntimeException | LinkageError e) {
			flint$extras = List.of();
			LogManager.getLogger("Flint").warn("Flint: the main menu blend stopped", e);
		} finally {
			com.flintclient.client.render.PixelFace.end(font);
		}
	}

	/** A click on the switch or a card is theirs (they lie clear of Minecraft's buttons). */
	@Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
	private void flint$clickExtras(int mouseX, int mouseY, int button, CallbackInfo ci) {
		try {
			for (MenuScaled extra : flint$extras) {
				if (extra.visible && extra.mouseClicked(new MouseButtonEvent(mouseX + 0.5, mouseY + 0.5, button), false)) {
					ci.cancel();
					return;
				}
			}
		} catch (RuntimeException | LinkageError e) {
			flint$extras = List.of();
			LogManager.getLogger("Flint").warn("Flint: the main menu switch stopped", e);
		}
	}
}

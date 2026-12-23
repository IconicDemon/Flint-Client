package com.flintclient.client.mixin;

import com.flintclient.client.FlintClient;
import com.flintclient.client.compat.GuiGraphics;
import com.flintclient.client.ui.screen.FlintTitleScreen;
import com.flintclient.client.ui.screen.MenuBlend;
import com.flintclient.client.ui.screen.VanillaTitleExtras;
import com.flintclient.client.ui.widget.MenuScaled;
import com.flintclient.client.ui.widget.MinecraftSplash;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.List;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Minecraft's own title screen, when the player chose it over Flint's main menu (the menu switch, or General › Vanilla Main
 * Menu): Flint's menu switch in its top-left corner, to come back, and the "What's new" and "Daily rewards" cards at the
 * bottom right ({@link VanillaTitleExtras}), each exactly as on Flint's menu; and while the player changes menus, Flint's
 * menu dissolving over it ({@link MenuBlend}). Only the exact vanilla class gets them (Flint's own main menu extends it but
 * lays itself out), and only while Flint's menu can run on this Minecraft. Minecraft 1.19.2 draws the screen on the
 * PoseStack it is handed.
 */
@Mixin(TitleScreen.class)
abstract class TitleScreenFlintButtonMixin extends Screen {
	@Unique
	private List<MenuScaled> flint$extras = List.of();
	/** Minecraft's splash line (null until its screen opens). */
	@Shadow
	private String splash;

	protected TitleScreenFlintButtonMixin(Component title) {
		super(title);
	}

	@Inject(method = "init", at = @At("TAIL"))
	private void flint$addExtras(CallbackInfo callback) {
		flint$extras = List.of();
		// Minecraft's title screen, or a plain stand-in another mod shows instead (FlintTitleScreen.minecraftsTitle).
		if (!FlintTitleScreen.minecraftsTitle(((Object) this).getClass()) || !FlintTitleScreen.fits()) {
			return;
		}
		// One splash line across the menu switch (lead 12-22): opened by the switch from Flint's menu, this screen shows Flint's
		// line; opened any other way (not a look at its buttons), Flint's menu takes this screen's line for when the player switches.
		if (!com.flintclient.client.ui.screen.ExternalButtons.probing()) {
			if (MenuBlend.openingVanilla()) {
				String line = MinecraftSplash.line();
				if (line != null) {
					splash = line;
				}
			} else {
				MinecraftSplash.adopt(splash);
			}
		}
		try {
			List<MenuScaled> extras = VanillaTitleExtras.build(this, width);
			for (MenuScaled extra : extras) {
				addRenderableWidget(extra);
			}
			flint$extras = extras;
		} catch (RuntimeException | LinkageError e) {
			FlintClient.LOGGER.warn("Flint: couldn't add Flint's menu switch and cards to Minecraft's title screen", e);
		}
	}

	/** Minecraft's own fade in (its words over its panorama), which the menu switch sets while the menus blend. */
	@Shadow
	@Mutable
	@Final
	private boolean fading;
	@Shadow
	private long fadeInStart;
	/** Whether the menu switch set the fade on this screen (it is put back to none once the blend is over). */
	@Unique
	private boolean flint$faded;

	/**
	 * Minecraft's words (its buttons, logo, splash and lines) on the menu switch's timeline while the menus blend, apart from its
	 * panorama ({@link MenuBlend#vanillaWords}): through its own fade (1.19 shows its words over its fade's second second, as
	 * newer Minecraft does), so they fade as Minecraft fades them, all on one alpha.
	 */
	@Inject(method = "render", at = @At("HEAD"))
	private void flint$wordsFade(PoseStack pose, int mouseX, int mouseY, float partialTick, CallbackInfo callback) {
		if (flint$extras.isEmpty()) {
			return;
		}
		float words = MenuBlend.vanillaWords(this);
		if (words >= 0.0F) {
			fading = true;
			fadeInStart = MenuBlend.fadeInStart(words);
			flint$faded = true;
		} else if (flint$faded) {
			fading = false;
			flint$faded = false;
		}
	}

	/**
	 * Right after Minecraft's panorama and its overlay, before its words: Flint's artwork crossing with it while the menus blend.
	 * While Minecraft's words show nothing, the rest of its drawing is skipped (it returns early there itself, past the hook at
	 * its end) and the end of it done here.
	 */
	@Inject(method = "render", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/gui/screens/TitleScreen;blit(Lcom/mojang/blaze3d/vertex/PoseStack;IIIIFFIIII)V", ordinal = 0,
		shift = At.Shift.AFTER), cancellable = true)
	private void flint$underWords(PoseStack pose, int mouseX, int mouseY, float partialTick, CallbackInfo callback) {
		if (flint$extras.isEmpty()) {
			return;
		}
		try {
			boolean skip = MenuBlend.underVanillaWords(GuiGraphics.of(pose), this);
			// Minecraft's words are drawn blended with its own colour (as its panorama's overlay left it).
			com.mojang.blaze3d.systems.RenderSystem.enableBlend();
			com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
			com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
			if (skip) {
				flint$end(pose, mouseX, mouseY, partialTick);
				callback.cancel();
			}
		} catch (RuntimeException | LinkageError e) {
			flint$extras = List.of();
			FlintClient.LOGGER.warn("Flint: the main menu blend stopped", e);
		}
	}

	@Inject(method = "render", at = @At("TAIL"))
	private void flint$blend(PoseStack pose, int mouseX, int mouseY, float partialTick, CallbackInfo callback) {
		flint$end(pose, mouseX, mouseY, partialTick);
	}

	/** The end of the screen's drawing: Flint's words leaving over it while the menus blend, then the switch and the cards. */
	@Unique
	private void flint$end(PoseStack pose, int mouseX, int mouseY, float partialTick) {
		if (flint$extras.isEmpty()) {
			return;
		}
		try {
			GuiGraphics graphics = GuiGraphics.of(pose);
			MenuBlend.paintOverVanilla(graphics, flint$extras, mouseX, mouseY, partialTick);
			if (!MenuBlend.drawingGhost()) {
				VanillaTitleExtras.paintTooltip(graphics);
			}
		} catch (RuntimeException | LinkageError e) {
			flint$extras = List.of();
			FlintClient.LOGGER.warn("Flint: the main menu blend stopped", e);
		}
	}
}

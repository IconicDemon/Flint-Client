package com.flintclient.client.mixin.v264;

import com.flintclient.client.FlintClient;
import com.flintclient.client.ui.screen.FlintTitleScreen;
import com.flintclient.client.ui.screen.MenuBlend;
import com.flintclient.client.ui.screen.VanillaTitleExtras;
import com.flintclient.client.ui.widget.MenuScaled;
import com.flintclient.client.ui.widget.MinecraftSplash;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.SplashRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 26.4's version of the shared {@code TitleScreenFlintButtonMixin} (26.4's title screen draw takes only the graphics, which
 * hold the pointer and frame time).
 *
 * <p>Minecraft's own title screen, when the player chose it over Flint's main menu (the menu switch, or General › Vanilla Main
 * Menu): Flint's menu switch in its top-left corner, to come back, and the "What's new" and "Daily rewards" cards at the
 * bottom right ({@link VanillaTitleExtras}), each exactly as on Flint's menu; and while the player changes menus, Flint's
 * menu dissolving over it ({@link MenuBlend}). Only the exact vanilla class gets them (Flint's own main menu extends it but
 * lays itself out), and only while Flint's menu can run on this Minecraft.
 */
@Mixin(TitleScreen.class)
abstract class TitleScreenFlintButtonMixin extends Screen {
	@Unique
	private List<MenuScaled> flint$extras = List.of();
	@Shadow
	private @Nullable SplashRenderer splash;

	protected TitleScreenFlintButtonMixin(Component title) {
		super(title);
	}

	@Inject(method = "init", at = @At("TAIL"))
	private void flint$addExtras(CallbackInfo callback) {
		flint$extras = List.of();
		// Minecraft's title screen, or a plain stand-in another mod shows instead (FlintTitleScreen.minecraftsTitle).
		if (!FlintTitleScreen.minecraftsTitle(((Object) this).getClass()) || !FlintTitleScreen.fits() || com.flintclient.client.ui.screen.ExternalButtons.probing()) {
			return;
		}
		flint$shareSplash();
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

	/**
	 * One splash line across the menu switch (lead 12-22): opened by the switch from Flint's menu, this screen shows Flint's line;
	 * opened any other way, Flint's menu takes this screen's line for when the player switches. Unreadable: each keeps its own.
	 * The shared line is drawn exactly as Minecraft draws its own (review 12-22, N1): it takes the style of the splash Minecraft
	 * picked (its yellow; Minecraft's splash yellow if that one has none), so the renderer's own shadow and pulse do the rest.
	 */
	@Unique
	private void flint$shareSplash() {
		try {
			Component picked = splash == null ? null : flint$words(splash);
			if (MenuBlend.openingVanilla()) {
				String line = MinecraftSplash.line();
				if (line != null) {
					Style style = picked != null && !Style.EMPTY.equals(picked.getStyle()) ? picked.getStyle() : Style.EMPTY.withColor(0xFFFF00);
					splash = new SplashRenderer(Component.literal(line).setStyle(style));
				}
			} else if (picked != null) {
				MinecraftSplash.adopt(picked.getString());
			}
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			FlintClient.LOGGER.debug("Flint: the title's splash line isn't shared", e);
		}
	}

	/** The words of a splash (its one Component). */
	@Unique
	private static @Nullable Component flint$words(SplashRenderer renderer) throws ReflectiveOperationException {
		for (Field f : SplashRenderer.class.getDeclaredFields()) {
			if (!Modifier.isStatic(f.getModifiers()) && f.getType() == Component.class) {
				f.setAccessible(true);
				return f.get(renderer) instanceof Component words ? words : null;
			}
		}
		return null;
	}

	/** Minecraft's own fade in (its words over its panorama), which the menu switch sets while the menus blend. */
	@Shadow
	private boolean fading;
	@Shadow
	private long fadeInStart;
	/** Whether the menu switch set the fade on this screen (it is put back to full once the blend is over). */
	@Unique
	private boolean flint$faded;

	/**
	 * Minecraft's words (its buttons, logo, splash and lines) on the menu switch's timeline while the menus blend, apart from its
	 * panorama ({@link MenuBlend#vanillaWords}): through its own fade, so they fade as Minecraft fades them, all on one alpha.
	 */
	@Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V", at = @At("HEAD"))
	private void flint$wordsFade(GuiGraphicsExtractor graphics, CallbackInfo callback) {
		if (flint$extras.isEmpty()) {
			return;
		}
		float words = MenuBlend.vanillaWords(this);
		if (words >= 0.0F || flint$faded) {
			fading = true;
			fadeInStart = MenuBlend.fadeInStart(words);
			flint$faded = words >= 0.0F;
		}
	}

	/**
	 * Right after Minecraft's panorama, before its words: Flint's artwork crossing with it while the menus blend. While Minecraft's
	 * words show nothing, the rest of its drawing is skipped (its words would be drawn at 0) and the end of it done here.
	 */
	@Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/gui/screens/TitleScreen;extractPanorama(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
		shift = At.Shift.AFTER), cancellable = true)
	private void flint$underWords(GuiGraphicsExtractor graphics, CallbackInfo callback) {
		if (flint$extras.isEmpty()) {
			return;
		}
		try {
			if (MenuBlend.underVanillaWords(graphics, this)) {
				flint$end(graphics);
				callback.cancel();
			}
		} catch (RuntimeException | LinkageError e) {
			flint$extras = List.of();
			FlintClient.LOGGER.warn("Flint: the main menu blend stopped", e);
		}
	}

	@Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V", at = @At("TAIL"))
	private void flint$blend(GuiGraphicsExtractor graphics, CallbackInfo callback) {
		flint$end(graphics);
	}

	/** The end of the screen's drawing: Flint's words leaving over it while the menus blend, then the switch and the cards. */
	@Unique
	private void flint$end(GuiGraphicsExtractor graphics) {
		if (flint$extras.isEmpty()) {
			return;
		}
		try {
			MenuBlend.paintOverVanilla(graphics, flint$extras, graphics.mouseX(), graphics.mouseY(), graphics.partialTicks());
			if (!MenuBlend.drawingGhost()) {
				VanillaTitleExtras.paintTooltip(graphics);
			}
		} catch (RuntimeException | LinkageError e) {
			flint$extras = List.of();
			FlintClient.LOGGER.warn("Flint: the main menu blend stopped", e);
		}
	}
}

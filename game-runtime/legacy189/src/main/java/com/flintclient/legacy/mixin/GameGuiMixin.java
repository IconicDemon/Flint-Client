package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import com.flintclient.client.control.hud.render.HudRenderer;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.platform.HudData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GameGui;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.scoreboard.ScoreboardObjective;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Flint's HUD in Minecraft's: the shared HUD (every line's) is drawn just before chat (so F1 hides it with the rest, and chat
 * and the player list draw over it); Custom Crosshair takes the crosshair's place, Scoreboard the sidebar's (where the HUD
 * editor puts it), Armor draws right after the hotbar and Saturation over the hunger bar right after it.
 */
@Mixin(GameGui.class)
public abstract class GameGuiMixin extends GuiElement {
	@Shadow
	@Final
	private Minecraft minecraft;

	@Shadow
	private int ticks;

	@Shadow
	protected abstract boolean hasCrosshair();

	@Shadow
	private void renderScoreboardObjective(ScoreboardObjective objective, Window window) {
	}

	/** Waypoint labels, under everything else on the HUD (after Minecraft's GUI projection and vignette, as wWaypoints draws them). */
	@Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/living/player/PlayerInventory;getArmor(I)Lnet/minecraft/item/ItemStack;"))
	private void flint$waypointLabels(float tickDelta, CallbackInfo ci) {
		if (Flint.ready() && Flint.modules().waypoints.enabled()) {
			try {
				com.flintclient.legacy.waypoints.WaypointRenderer.labels(tickDelta);
			} catch (RuntimeException e) {
				Flint.fault(Flint.modules().waypoints, e);
			}
		}
	}

	@Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/chat/ChatGui;render(I)V"))
	private void flint$hud(float tickDelta, CallbackInfo ci) {
		if (!Flint.ready() || !Flint.hudOn() || com.flintclient.legacy.pov.PovSession189.open()) {
			return;
		}
		// The shared HUD sets up its own projection (window pixels), so where Minecraft has moved to for chat doesn't matter.
		long start = com.flintclient.legacy.HudTiming.ON ? com.flintclient.legacy.HudTiming.start() : 0;
		try {
			HudRenderer.render(Frame.get());
		} catch (RuntimeException | LinkageError e) {
			Flint.hudFailed(e);
		} finally {
			GlStateManager.disableAlphaTest();
			Flint.modules().scoreboard.frameEnd();
			if (com.flintclient.legacy.HudTiming.ON) {
				com.flintclient.legacy.HudTiming.add(start);
			}
		}
	}

	/** Drop Prevention's highlight on the hotbar slots holding protected items, right after the hotbar. */
	@Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GameGui;renderHotbar(Lnet/minecraft/client/render/Window;F)V",
		shift = At.Shift.AFTER))
	private void flint$dropPrevention(float tickDelta, CallbackInfo ci) {
		if (Flint.ready() && Flint.modules().dropPrevention.enabled()) {
			try {
				Flint.modules().dropPrevention.hotbar(HudData.guiWidth(), HudData.guiHeight());
			} catch (RuntimeException e) {
				Flint.fault(Flint.modules().dropPrevention, e);
			}
			GlStateManager.color4f(1, 1, 1, 1);
			minecraft.getTextureManager().bind(ICONS_LOCATION);
		}
	}

	/** Armor, right after the hotbar (so F1 and the spectator menu hide it as they hide the hotbar). */
	@Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GameGui;renderHotbar(Lnet/minecraft/client/render/Window;F)V",
		shift = At.Shift.AFTER))
	private void flint$armor(float tickDelta, CallbackInfo ci) {
		if (Flint.ready() && Flint.modules().armorStatus.enabled()) {
			long start = com.flintclient.legacy.HudTiming.ON ? com.flintclient.legacy.HudTiming.start() : 0;
			try {
				Flint.modules().armorStatus.draw(HudData.guiWidth(), HudData.guiHeight());
			} catch (RuntimeException e) {
				Flint.fault(Flint.modules().armorStatus, e);
			}
			if (com.flintclient.legacy.HudTiming.ON) {
				com.flintclient.legacy.HudTiming.add(start);
			}
			minecraft.getTextureManager().bind(ICONS_LOCATION);
		}
	}

	/**
	 * The crosshair: Flint's in Minecraft's place while Custom Crosshair is on, and none while one of Flint's screens is open
	 * (they are see-through over the game and the rest of the HUD stays live under them, but the crosshair would show through
	 * between their buttons).
	 */
	@Redirect(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GameGui;hasCrosshair()Z"))
	private boolean flint$crosshair(GameGui gui) {
		// Sharp half-step GUI (SharpGui189): the crosshair inverts the colour behind it, so it is drawn straight onto the window
		// (what the HUD drew so far shrunk there first) until the blend is set back after it (flint$qaCrosshairDrawn).
		com.flintclient.legacy.mods.SharpGui189.windowBegin();
		if (minecraft.screen != null && minecraft.screen.getClass().getName().startsWith("com.flintclient.")
			&& !com.flintclient.legacy.pov.PovSession189.inHudPass()) {
			return false;
		}
		boolean shown = hasCrosshair();
		com.flintclient.legacy.ui.QaCrosshair.Listener qa = com.flintclient.legacy.ui.QaCrosshair.listener;
		if (qa != null) {
			qa.beforeDraw(shown);
		}
		if (!Flint.ready() || !Flint.modules().crosshair.replaces()) {
			return shown;
		}
		if (shown || minecraft.screen == null && Flint.modules().crosshair.overDebug()) {
			try {
				Flint.modules().crosshair.draw();
			} catch (RuntimeException e) {
				Flint.fault(Flint.modules().crosshair, e);
			}
			minecraft.getTextureManager().bind(ICONS_LOCATION);
			GlStateManager.enableBlend();
		}
		return false;
	}

	/** Sharp half-step GUI (SharpGui189): the vignette darkens what is behind it, so it is drawn straight onto the window. */
	@Inject(method = "renderVignette", at = @At("HEAD"))
	private void flint$sharpVignetteBegin(float brightness, net.minecraft.client.render.Window window, CallbackInfo ci) {
		com.flintclient.legacy.mods.SharpGui189.windowBegin();
	}

	@Inject(method = "renderVignette", at = @At("RETURN"))
	private void flint$sharpVignetteEnd(float brightness, net.minecraft.client.render.Window window, CallbackInfo ci) {
		com.flintclient.legacy.mods.SharpGui189.windowEnd();
	}

	/** QA (the QA mod's listener, QaCrosshair): right after Minecraft's crosshair is drawn (the blend set back after it), and at the end of the HUD. */
	@Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/platform/GlStateManager;blendFuncSeparate(IIII)V", ordinal = 2))
	private void flint$qaCrosshairDrawn(float tickDelta, CallbackInfo ci) {
		com.flintclient.legacy.mods.SharpGui189.windowEnd();
		com.flintclient.legacy.ui.QaCrosshair.Listener qa = com.flintclient.legacy.ui.QaCrosshair.listener;
		if (qa != null) {
			qa.afterDraw(false);
		}
	}

	@Inject(method = "render", at = @At("TAIL"))
	private void flint$qaHudDone(float tickDelta, CallbackInfo ci) {
		com.flintclient.legacy.ui.QaCrosshair.Listener qa = com.flintclient.legacy.ui.QaCrosshair.listener;
		if (qa != null) {
			qa.afterDraw(true);
		}
	}

	@Redirect(method = "render", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/gui/GameGui;renderScoreboardObjective(Lnet/minecraft/scoreboard/ScoreboardObjective;Lnet/minecraft/client/render/Window;)V"))
	private void flint$scoreboard(GameGui gui, ScoreboardObjective objective, Window window) {
		if (Flint.ready() && Flint.modules().scoreboard.enabled()) {
			long start = com.flintclient.legacy.HudTiming.ON ? com.flintclient.legacy.HudTiming.start() : 0;
			Flint.modules().scoreboard.draw(objective, ticks);
			if (com.flintclient.legacy.HudTiming.ON) {
				com.flintclient.legacy.HudTiming.add(start);
			}
		} else {
			renderScoreboardObjective(objective, window);
		}
	}

	/** Streamer Mode on Minecraft's own sidebar (Scoreboard off): its title and lines with your name and the server's address hidden. */
	@Redirect(method = "renderScoreboardObjective", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/TextRenderer;draw(Ljava/lang/String;III)I"))
	private int flint$sidebarText(net.minecraft.client.render.TextRenderer font, String text, int x, int y, int color) {
		return font.draw(Flint.ready() ? Flint.modules().streamerMode.screen(text) : text, x, y, color);
	}

	@Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GameGui;renderStatusBars(Lnet/minecraft/client/render/Window;)V",
		shift = At.Shift.AFTER))
	private void flint$saturation(float tickDelta, CallbackInfo ci) {
		if (Flint.ready() && Flint.modules().saturation.enabled()) {
			Flint.modules().saturation.drawOverlay(HudData.guiWidth(), HudData.guiHeight());
			minecraft.getTextureManager().bind(ICONS_LOCATION);
		}
	}

	/** Item Info takes the place of Minecraft's item name over the hotbar while it is on, as on every line. */
	@Inject(method = "renderSelectedItemName", at = @At("HEAD"), cancellable = true)
	private void flint$itemInfo(Window window, CallbackInfo ci) {
		if (Flint.ready() && Flint.modules().itemInfo.enabled()) {
			ci.cancel();
		}
	}
}

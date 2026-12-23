package com.flintclient.legacy.mixin;

import com.flintclient.client.control.feature.AutoHide;
import com.flintclient.legacy.Flint;
import com.flintclient.legacy.mods.AutohideHud;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GameGui;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Autohide HUD: the hotbar, the experience and jump bars, and the health, armor, food and air rows drawn slid down, or not at all,
 * as the mod says. Inside Minecraft's own methods (their callers keep Flint's other hooks). Health and armor are the left half of
 * the status rows, food and air the right half: when they slide apart the rows are drawn twice, each half clipped to its side.
 */
@Mixin(GameGui.class)
public abstract class AutohideGuiMixin {
	@Shadow
	private Minecraft minecraft;
	@Unique
	private boolean flint$hotbarMoved;
	@Unique
	private boolean flint$xpMoved;
	@Unique
	private boolean flint$jumpMoved;
	@Unique
	private boolean flint$statusMoved;
	@Unique
	private boolean flint$splitting;

	@Shadow
	private void renderStatusBars(Window window) {
	}

	@Unique
	private static float flint$shift(int part) {
		// Under a Flint menu with its top bar (Right Shift, Cosmetics, Store, Social) the hotbar and the bars over it are not drawn,
		// whatever Autohide says: they read as part of the page in a short window (fit review 12-22). Back when it closes.
		if (flint$underMenu()) {
			return AutohideHud.GONE;
		}
		return Flint.ready() ? Flint.modules().autohideHud.shift(part) : 0;
	}

	@Unique
	private static boolean flint$underMenu() {
		try {
			return com.flintclient.client.ui.kit.KitScreen.flintMenuOpen();
		} catch (RuntimeException | LinkageError e) {
			return false;
		}
	}

	/** Starts drawing a hotbar part {@code shift} down (pushed when moved); false when it is not drawn at all. */
	@Unique
	private static boolean flint$begin(float shift) {
		if (shift == AutohideHud.GONE) {
			return false;
		}
		if (shift != 0) {
			GlStateManager.pushMatrix();
			GlStateManager.translatef(0, shift, 0);
		}
		return true;
	}

	@Inject(method = "renderHotbar(Lnet/minecraft/client/render/Window;F)V", at = @At("HEAD"), cancellable = true)
	private void flint$hotbarStart(Window window, float tickDelta, CallbackInfo ci) {
		float shift = flint$shift(AutoHide.HOTBAR);
		if (!flint$begin(shift)) {
			ci.cancel();
		} else {
			flint$hotbarMoved = shift != 0;
		}
	}

	@Inject(method = "renderHotbar(Lnet/minecraft/client/render/Window;F)V", at = @At("RETURN"))
	private void flint$hotbarEnd(Window window, float tickDelta, CallbackInfo ci) {
		if (flint$hotbarMoved) {
			flint$hotbarMoved = false;
			GlStateManager.popMatrix();
		}
	}

	@Inject(method = "renderXpBar(Lnet/minecraft/client/render/Window;I)V", at = @At("HEAD"), cancellable = true)
	private void flint$xpStart(Window window, int x, CallbackInfo ci) {
		float shift = flint$shift(AutoHide.HOTBAR);
		if (!flint$begin(shift)) {
			ci.cancel();
		} else {
			flint$xpMoved = shift != 0;
		}
	}

	@Inject(method = "renderXpBar(Lnet/minecraft/client/render/Window;I)V", at = @At("RETURN"))
	private void flint$xpEnd(Window window, int x, CallbackInfo ci) {
		if (flint$xpMoved) {
			flint$xpMoved = false;
			GlStateManager.popMatrix();
		}
	}

	@Inject(method = "renderJumpBar(Lnet/minecraft/client/render/Window;I)V", at = @At("HEAD"), cancellable = true)
	private void flint$jumpStart(Window window, int x, CallbackInfo ci) {
		float shift = flint$shift(AutoHide.HOTBAR);
		if (!flint$begin(shift)) {
			ci.cancel();
		} else {
			flint$jumpMoved = shift != 0;
		}
	}

	@Inject(method = "renderJumpBar(Lnet/minecraft/client/render/Window;I)V", at = @At("RETURN"))
	private void flint$jumpEnd(Window window, int x, CallbackInfo ci) {
		if (flint$jumpMoved) {
			flint$jumpMoved = false;
			GlStateManager.popMatrix();
		}
	}

	@Inject(method = "renderStatusBars(Lnet/minecraft/client/render/Window;)V", at = @At("HEAD"), cancellable = true)
	private void flint$statusStart(Window window, CallbackInfo ci) {
		if (!flint$splitting && flint$underMenu()) {
			ci.cancel();
			return;
		}
		if (flint$splitting || !Flint.ready() || !Flint.modules().autohideHud.enabled()) {
			return;
		}
		float health = flint$shift(AutoHide.HEALTH);
		float food = flint$shift(AutoHide.FOOD);
		if (health == food) {
			if (health == AutohideHud.GONE) {
				ci.cancel();
			} else if (health != 0) {
				flint$statusMoved = true;
				GlStateManager.pushMatrix();
				GlStateManager.translatef(0, health, 0);
			}
			return;
		}
		// Apart: each half clipped to its side of the screen, slid by its own amount.
		ci.cancel();
		int half = minecraft.width / 2;
		flint$splitting = true;
		GL11.glEnable(GL11.GL_SCISSOR_TEST);
		try {
			flint$half(window, health, 0, half);
			flint$half(window, food, half, minecraft.width - half);
		} finally {
			GL11.glDisable(GL11.GL_SCISSOR_TEST);
			com.flintclient.legacy.mods.SharpGui189.scissorOff();
			flint$splitting = false;
		}
	}

	@Unique
	private void flint$half(Window window, float shift, int x, int width) {
		if (shift == AutohideHud.GONE) {
			return;
		}
		com.flintclient.legacy.mods.SharpGui189.scissor(x, 0, width, minecraft.height); // the sharp GUI's target, when bound
		GlStateManager.pushMatrix();
		GlStateManager.translatef(0, shift, 0);
		renderStatusBars(window);
		GlStateManager.popMatrix();
	}

	@Inject(method = "renderStatusBars(Lnet/minecraft/client/render/Window;)V", at = @At("RETURN"))
	private void flint$statusEnd(Window window, CallbackInfo ci) {
		if (flint$statusMoved) {
			flint$statusMoved = false;
			GlStateManager.popMatrix();
		}
	}
}

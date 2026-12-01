package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import net.minecraft.client.gui.BossBar;
import net.minecraft.client.gui.GameGui;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.platform.GlStateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Boss Bar: 1.8.9's {@code renderBossBars} hidden, or drawn at the module's placed spot, its name in the mod's style. */
@Mixin(GameGui.class)
public abstract class BossBarMixin {
	@Unique
	private boolean flint$bossMoved;

	@Inject(method = "renderBossBars()V", at = @At("HEAD"), cancellable = true)
	private void flint$bossStart(CallbackInfo ci) {
		if (!Flint.ready() || !Flint.modules().bossBar.enabled()) {
			return;
		}
		if (Flint.modules().bossBar.hide.on()) {
			// Minecraft counts the bar down as it draws it: keep that, so it still goes away when the boss does.
			if (BossBar.name != null && BossBar.timer > 0) {
				BossBar.timer--;
			}
			ci.cancel();
			return;
		}
		if (BossBar.name != null && BossBar.timer > 0) {
			flint$bossMoved = Flint.modules().bossBar.begin();
		}
	}

	@Inject(method = "renderBossBars()V", at = @At("RETURN"))
	private void flint$bossEnd(CallbackInfo ci) {
		if (flint$bossMoved) {
			flint$bossMoved = false;
			GlStateManager.popMatrix();
		}
	}

	@Redirect(method = "renderBossBars()V", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/render/TextRenderer;drawWithShadow(Ljava/lang/String;FFI)I"))
	private int flint$bossName(TextRenderer font, String text, float x, float y, int color) {
		if (Flint.ready() && Flint.modules().bossBar.enabled()) {
			return Flint.modules().bossBar.name(font, text, x, y, color);
		}
		return font.drawWithShadow(text, x, y, color);
	}
}

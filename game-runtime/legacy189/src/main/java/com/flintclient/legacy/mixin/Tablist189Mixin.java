package com.flintclient.legacy.mixin;

import com.flintclient.legacy.Flint;
import com.flintclient.legacy.mods.Tablist;
import com.google.common.collect.Ordering;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.overlay.PlayerTabOverlay;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.network.Connection;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tablist in 1.8.9's player list ({@link Tablist}): header and footer hidden, heads hidden, the ping column wider for numbers and
 * drawn as them, you first, more players, the panels and rows in the module's colours. With the mod off every hook hands back
 * what Minecraft had.
 */
@Mixin(PlayerTabOverlay.class)
public abstract class Tablist189Mixin {
	private static Tablist flint$tab() {
		return Flint.ready() ? Flint.modules().tablist : null;
	}

	@Redirect(method = "render", at = @At(value = "FIELD", target = "Lnet/minecraft/client/gui/overlay/PlayerTabOverlay;header:Lnet/minecraft/text/Text;"))
	private Text flint$header(PlayerTabOverlay self) {
		Tablist tab = flint$tab();
		return tab != null && tab.hidesHeader() ? null : ((Tablist189Accessor) self).flint$header();
	}

	@Redirect(method = "render", at = @At(value = "FIELD", target = "Lnet/minecraft/client/gui/overlay/PlayerTabOverlay;footer:Lnet/minecraft/text/Text;"))
	private Text flint$footer(PlayerTabOverlay self) {
		Tablist tab = flint$tab();
		return tab != null && tab.hidesFooter() ? null : ((Tablist189Accessor) self).flint$footer();
	}

	/** Heads show on an encrypted (online) connection or in singleplayer: neither, when hidden. */
	@Redirect(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;isIntegratedServerRunning()Z"))
	private boolean flint$headsLocal(Minecraft mc) {
		Tablist tab = flint$tab();
		return (tab == null || !tab.hidesHeads()) && mc.isIntegratedServerRunning();
	}

	@Redirect(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/network/Connection;isEncrypted()Z"))
	private boolean flint$headsOnline(Connection connection) {
		Tablist tab = flint$tab();
		return (tab == null || !tab.hidesHeads()) && connection.isEncrypted();
	}

	@Redirect(method = "render", at = @At(value = "INVOKE", target = "Lcom/google/common/collect/Ordering;sortedCopy(Ljava/lang/Iterable;)Ljava/util/List;"))
	private List<PlayerInfo> flint$order(Ordering<PlayerInfo> ordering, Iterable<PlayerInfo> players) {
		List<PlayerInfo> list = ordering.sortedCopy(players);
		Tablist tab = flint$tab();
		if (tab != null) {
			tab.order(list);
		}
		return list;
	}

	@ModifyConstant(method = "render", constant = @Constant(intValue = 80))
	private int flint$limit(int vanilla) {
		Tablist tab = flint$tab();
		return tab == null ? vanilla : tab.limit(vanilla);
	}

	@ModifyConstant(method = "render", constant = @Constant(intValue = 13))
	private int flint$pingWidth(int vanilla) {
		Tablist tab = flint$tab();
		return tab == null ? vanilla : tab.pingWidth(vanilla);
	}

	@ModifyArg(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/overlay/PlayerTabOverlay;fill(IIIII)V"), index = 4)
	private int flint$fill(int color) {
		Tablist tab = flint$tab();
		return tab == null ? color : tab.fill(color);
	}

	@Inject(method = "renderPing", at = @At("HEAD"), cancellable = true)
	private void flint$ping(int width, int x, int y, PlayerInfo info, CallbackInfo ci) {
		Tablist tab = flint$tab();
		if (tab == null) {
			return;
		}
		try {
			if (tab.drawPing(width, x, y, info)) {
				ci.cancel();
			}
		} catch (RuntimeException e) {
			Flint.fault(tab, e);
		}
	}
}

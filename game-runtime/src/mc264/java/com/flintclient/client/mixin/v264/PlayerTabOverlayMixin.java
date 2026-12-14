package com.flintclient.client.mixin.v264;

import com.flintclient.client.control.platform.Mc263Overlay;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tab Editor and Nick Hider in the player list on 26.4 (the shared feature.PlayerTabOverlayMixin is 26.3's): header, footer,
 * heads, ping as a number, and hidden names. 26.4 draws the list in extractContents (26.3's extractRenderState with the
 * scoreboard, unchanged inside), so the same points are hooked there.
 */
@Mixin(PlayerTabOverlay.class)
abstract class PlayerTabOverlayMixin {
	@ModifyExpressionValue(method = "extractContents(Lnet/minecraft/client/gui/GuiGraphicsExtractor;ILnet/minecraft/world/scores/Scoreboard;Lnet/minecraft/world/scores/Objective;)V", at = @At(value = "FIELD",
		target = "Lnet/minecraft/client/gui/components/PlayerTabOverlay;header:Lnet/minecraft/network/chat/Component;"))
	private @Nullable Component flint$header(@Nullable Component header) {
		return Mc263Overlay.tabHideHeader() ? null : Mc263Overlay.screenText(header);
	}

	@ModifyExpressionValue(method = "extractContents(Lnet/minecraft/client/gui/GuiGraphicsExtractor;ILnet/minecraft/world/scores/Scoreboard;Lnet/minecraft/world/scores/Objective;)V", at = @At(value = "FIELD",
		target = "Lnet/minecraft/client/gui/components/PlayerTabOverlay;footer:Lnet/minecraft/network/chat/Component;"))
	private @Nullable Component flint$footer(@Nullable Component footer) {
		return Mc263Overlay.tabHideFooter() ? null : Mc263Overlay.screenText(footer);
	}

	@ModifyExpressionValue(method = "extractContents(Lnet/minecraft/client/gui/GuiGraphicsExtractor;ILnet/minecraft/world/scores/Scoreboard;Lnet/minecraft/world/scores/Objective;)V", at = @At(value = "INVOKE", target = com.flintclient.client.compat.McCompat.TAB_HEADS))
	private boolean flint$heads(boolean showHead) {
		return showHead && !Mc263Overlay.tabHideHeads();
	}

	@Inject(method = "extractPingIcon", at = @At("HEAD"), cancellable = true)
	private void flint$pingNumber(GuiGraphicsExtractor graphics, int slotWidth, int xo, int yo, PlayerInfo info, CallbackInfo callback) {
		if (Mc263Overlay.tabPing(graphics, slotWidth, xo, yo, info)) {
			callback.cancel();
		}
	}

	/** Tab Editor's ping numbers (Ping View) need a wider column than the bars. */
	@ModifyExpressionValue(method = "extractContents(Lnet/minecraft/client/gui/GuiGraphicsExtractor;ILnet/minecraft/world/scores/Scoreboard;Lnet/minecraft/world/scores/Objective;)V", at = @At(value = "CONSTANT", args = "intValue=13"), require = 0)
	private int flint$pingWidth(int width) {
		return Mc263Overlay.tabPingWidth(width);
	}

	@ModifyReturnValue(method = "getNameForDisplay", at = @At("RETURN"))
	private Component flint$name(Component name, PlayerInfo info) {
		return com.flintclient.client.control.platform.Mc263Nametags.tabBadge(info, Mc263Overlay.tabName(info, name));
	}

	@WrapOperation(method = "extractContents(Lnet/minecraft/client/gui/GuiGraphicsExtractor;ILnet/minecraft/world/scores/Scoreboard;Lnet/minecraft/world/scores/Objective;)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fill(IIIII)V"))
	private void flint$panels(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, int color, Operation<Void> original) {
		original.call(graphics, x0, y0, x1, y1, color == Integer.MIN_VALUE ? Mc263Overlay.tabBackground(color) : color);
	}

	@ModifyExpressionValue(method = "extractContents(Lnet/minecraft/client/gui/GuiGraphicsExtractor;ILnet/minecraft/world/scores/Scoreboard;Lnet/minecraft/world/scores/Objective;)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Options;getBackgroundColor(I)I"))
	private int flint$rows(int color) {
		return Mc263Overlay.tabRow(color);
	}

	@ModifyExpressionValue(method = "getPlayerInfos", at = @At(value = "CONSTANT", args = "longValue=80"), require = 0)
	private long flint$limit(long limit) {
		return Mc263Overlay.tabLimit(limit);
	}

	@ModifyReturnValue(method = "getPlayerInfos", at = @At("RETURN"))
	private java.util.List<PlayerInfo> flint$order(java.util.List<PlayerInfo> list) {
		return Mc263Overlay.tabOrder(list);
	}
}

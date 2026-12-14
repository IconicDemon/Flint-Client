package com.flintclient.client.compat;

import java.util.Set;

/**
 * The shared hooks (flintclient.client.mixins.json) this Minecraft line replaces with hooks of its own, listed in its version
 * mixin json: {@link com.flintclient.client.FlintMixinPlugin} leaves those shared ones out. 26.4 changed the methods these
 * hook (the GUI's draws take only the graphics, inventory slots became widgets, F3 lays out by groups, and so on), so each has
 * a 26.4 version of the same name in mixin/v264 that does what the shared one does on 26.3. Read while mixins load: no
 * Minecraft class here.
 */
public final class VersionMixins {
	private static final String SHARED = "com.flintclient.client.mixin.";
	private static final Set<String> REPLACED = Set.of(
		"feature.ChatScreenMixin",
		"feature.HudFeatureMixin",
		"feature.ScreenWatermarkMixin",
		"feature.ScreenContainerAnimationMixin",
		"TitleScreenFlintButtonMixin",
		"LoadingOverlayFadeMixin",
		"feature.GuiGraphicsDarkMixin",
		"feature.GlintTooltipMixin",
		"feature.GlintScreenTooltipMixin",
		"feature.GuiRendererScaleMixin",
		"feature.AbstractContainerScreenMixin",
		"feature.InventoryEffectsMixin",
		"feature.InventoryScreenAnimationMixin",
		"feature.InventoryDollMixin",
		"feature.PlayerTabOverlayMixin",
		"feature.AvatarRendererMixin",
		"feature.EquipmentOverlayMixin",
		"feature.SpyglassZoomMixin",
		"feature.ChatComponentMixin",
		"feature.ChatHeadsConnectionMixin",
		"feature.ChatHeadsSuggestionsMixin",
		"feature.CustomF3Mixin",
		"feature.DebugScreenEntryListMixin",
		"feature.ToastManagerMixin",
		"ncr.NcrOnlineServerEntryMixin",
		"ncr.NcrPlayerEntryMixin");

	private VersionMixins() {
	}

	public static boolean replaced(String mixinClassName) {
		return mixinClassName.startsWith(SHARED) && REPLACED.contains(mixinClassName.substring(SHARED.length()));
	}
}

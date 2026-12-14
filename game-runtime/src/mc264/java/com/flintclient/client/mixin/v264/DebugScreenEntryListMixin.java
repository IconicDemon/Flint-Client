package com.flintclient.client.mixin.v264;

import com.flintclient.client.control.feature.Mods;
import com.flintclient.client.control.model.mods.ToolMods.CustomF3;
import com.flintclient.client.control.platform.Mc263BetterF3;
import java.util.List;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.client.gui.components.debug.DebugScreenEntryList;
import net.minecraft.resources.ResourceKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Custom F3 (BetterF3) on 26.4: the shared {@code feature.DebugScreenEntryListMixin}, the same in every way. 26.4 names
 * entries by registry key, so the 3D crosshair check is made here on the key, with Mc263BetterF3's own conditions (the
 * screen is Flint's, read from what it hands Minecraft's entry loop, and Hide crosshair is on).
 */
@Mixin(DebugScreenEntryList.class)
abstract class DebugScreenEntryListMixin implements Mc263BetterF3.Entries {
	@Shadow
	private boolean isOverlayVisible;

	@Shadow
	public abstract void rebuildCurrentList();

	@Override
	public void flint$setOverlay(boolean visible) {
		isOverlayVisible = visible;
		rebuildCurrentList();
	}

	@Inject(method = "setOverlayVisible", at = @At("HEAD"), cancellable = true)
	private void flint$animate(boolean visible, CallbackInfo callback) {
		if (Mc263BetterF3.setOverlay(this, isOverlayVisible, visible)) {
			callback.cancel();
		}
	}

	@Inject(method = "isCurrentlyEnabled", at = @At("HEAD"), cancellable = true)
	private void flint$hideCrosshair(ResourceKey<DebugScreenEntry> key, CallbackInfoReturnable<Boolean> callback) {
		if (key == DebugScreenEntries.THREE_DIMENSIONAL_CROSSHAIR && !Mc263BetterF3.enabled(List.of()).isEmpty()
			&& Mods.state(Mods.index(CustomF3.ID)).bool(CustomF3.HIDE_CROSSHAIR)) {
			callback.setReturnValue(false);
		}
	}
}

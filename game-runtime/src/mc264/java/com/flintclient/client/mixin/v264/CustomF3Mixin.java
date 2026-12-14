package com.flintclient.client.mixin.v264;

import com.flintclient.client.compat.McCompat;
import com.flintclient.client.control.platform.Mc263BetterF3;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.Collection;
import java.util.List;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.client.gui.components.debug.DebugScreenEntryList;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Custom F3 (BetterF3) on 26.4: the shared {@code feature.CustomF3Mixin}, the same in every way. 26.4's debug screen keys its
 * entries by registry key, and lays its lines out in groups that each column adds as it goes (no per-column method to stand
 * in for): while Flint draws the screen, Minecraft is handed one key no entry has, so it gathers and lays out nothing, and
 * Flint's two columns are drawn where Minecraft's were, after the column layout and before the charts, in the same scaled pose.
 */
@Mixin(DebugScreenOverlay.class)
abstract class CustomF3Mixin implements Mc263BetterF3.Charts {
	@Unique
	private static @Nullable List<ResourceKey<DebugScreenEntry>> flint$none;

	@Shadow
	private boolean renderProfilerChart;
	@Shadow
	private boolean renderFpsCharts;

	@Shadow
	public abstract void toggleNetworkCharts();

	@Override
	public boolean flint$fpsCharts() {
		return renderFpsCharts;
	}

	@Override
	public void flint$showCharts(boolean profiler, boolean fps) {
		renderProfilerChart |= profiler;
		renderFpsCharts |= fps;
	}

	@Override
	public void flint$toggleNetworkCharts() {
		toggleNetworkCharts();
	}

	@Inject(method = "extractRenderState", at = @At("HEAD"))
	private void flint$begin(GuiGraphicsExtractor graphics, CallbackInfo callback) {
		Mc263BetterF3.begin(graphics);
	}

	@Inject(method = "extractRenderState", at = @At("RETURN"))
	private void flint$end(GuiGraphicsExtractor graphics, CallbackInfo callback) {
		Mc263BetterF3.end(graphics);
	}

	/** The entries Minecraft gathers lines from: none while Flint draws the screen (Mc263BetterF3.enabled's id, as a key). */
	@WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/gui/components/debug/DebugScreenEntryList;getCurrentlyEnabled()Ljava/util/Collection;"))
	private Collection<ResourceKey<DebugScreenEntry>> flint$entries(DebugScreenEntryList entries,
		Operation<Collection<ResourceKey<DebugScreenEntry>>> original) {
		Collection<ResourceKey<DebugScreenEntry>> vanilla = original.call(entries);
		Collection<Identifier> flint = Mc263BetterF3.enabled(List.of());
		if (flint.isEmpty()) {
			return vanilla;
		}
		List<ResourceKey<DebugScreenEntry>> none = flint$none;
		if (none == null) {
			none = List.of(ResourceKey.create(BuiltInClientRegistries.DEBUG_SCREEN_ENTRY.key(), flint.iterator().next()));
			flint$none = none;
		}
		return none;
	}

	@WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/gui/components/debug/DebugScreenEntryList;isOverlayVisible()Z"))
	private boolean flint$helpLines(DebugScreenEntryList entries, Operation<Boolean> original) {
		return Mc263BetterF3.overlayVisible(original.call(entries));
	}

	@Inject(method = "extractRenderState", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
		target = "Lnet/minecraft/client/gui/components/debug/DebugScreenEntryList;getCurrentlyEnabled()Ljava/util/Collection;"))
	private void flint$fontScale(GuiGraphicsExtractor graphics, CallbackInfo callback) {
		Mc263BetterF3.scale(graphics);
	}

	@Inject(method = "extractRenderState", at = @At(value = "INVOKE", ordinal = 0,
		target = "Lnet/minecraft/util/profiling/ProfilerFiller;push(Ljava/lang/String;)V"))
	private void flint$animate(GuiGraphicsExtractor graphics, CallbackInfo callback) {
		Mc263BetterF3.animate();
	}

	/** Flint's columns, left then right as 26.3 drew them, once Minecraft's (empty while Flint draws) are laid out. */
	@Inject(method = "extractRenderState", at = @At(value = "INVOKE", ordinal = 1,
		target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;nextStratum()V"))
	private void flint$columns(GuiGraphicsExtractor graphics, CallbackInfo callback) {
		int width = McCompat.f3Width(graphics);
		Mc263BetterF3.drawColumn(graphics, true, width);
		Mc263BetterF3.drawColumn(graphics, false, width);
	}

	@Inject(method = "<init>", at = @At("RETURN"))
	private void flint$autoStart(CallbackInfo callback) {
		Mc263BetterF3.autoStart(this);
	}

	@Inject(method = "reset", at = @At("RETURN"))
	private void flint$autoStartAgain(CallbackInfo callback) {
		Mc263BetterF3.autoStart(this);
	}

	@Inject(method = "showDebugScreen", at = @At("HEAD"), cancellable = true)
	private void flint$shown(CallbackInfoReturnable<Boolean> callback) {
		Boolean shown = Mc263BetterF3.showDebugScreen();
		if (shown != null) {
			callback.setReturnValue(shown);
		}
	}
}

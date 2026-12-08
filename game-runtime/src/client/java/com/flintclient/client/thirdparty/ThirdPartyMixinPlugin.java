package com.flintclient.client.thirdparty;

import java.util.List;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Flint's small, optional fixes for other mods a player may have installed ({@code flintclient.thirdparty.mixins.json}):
 * each applies only when its mod is loaded, and a mixin that no longer finds its target in a newer release of that mod is
 * simply skipped (the config isn't required and requires no injection), so the other mod always keeps working.
 *
 * <p>Walksy Lib ({@code walksylib}): its "&lt;mod&gt; &lt;version&gt; is out" toast is not shown (the update stays listed in
 * Walksy Lib's own panel, where it is installed), and on Flint's main menu its other toasts start below the menu's top bar.
 *
 * <p>Dynamic FPS ({@code dynamic_fps}): a visible game set to "no limit" while unfocused or hovered draws as when focused
 * ({@link com.flintclient.client.perf.DynamicFpsVisible}).
 * <p>Essential ({@code essential}, from its {@code essential-container} jar): a player's Flint items come first; Essential's item
 * in the same slot isn't drawn on them ({@code EssentialCosmeticsMixin}, in its own config added once Essential's classes are
 * there: {@link EssentialMixins}).
 */
public final class ThirdPartyMixinPlugin implements IMixinConfigPlugin {
	@Override
	public void onLoad(String mixinPackage) {
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		// Anti-tamper: these third-party-compat hooks only matter when Flint itself is running, so an unverified launch
		// (enforcement on) skips them too, same as Flint's own mixins.
		if (!com.flintclient.client.integrity.Integrity.active()) {
			return false;
		}
		if (mixinClassName.contains(".Walksy")) {
			return FabricLoader.getInstance().isModLoaded("walksylib");
		}
		if (mixinClassName.contains(".DynamicFps")) {
			// Every line, 26.1 (Dynamic FPS 3.11.7) too. For "no limit" with VSync off both hooks hand Dynamic FPS the very
			// values it uses without them (260 and false), so its state, VSync and frame limit never change; a focused game
			// only reads targetFrameRate once a frame (checkForRender) and never enableVsync. The 26.1 slowdown that gated
			// them on 11-27 (706dde04) was the PC's load: those QA games were focused on their hidden desktop.
			return FabricLoader.getInstance().isModLoaded("dynamic_fps");
		}
		if (mixinClassName.contains(".BetterGuiScale")) {
			// Better GUI Scale (1.21.11): Flint reads its exact fraction and has it draw Flint screens straight to the window.
			return FabricLoader.getInstance().isModLoaded("betterguiscale");
		}
		if (mixinClassName.contains(".Essential")) {
			FabricLoader loader = FabricLoader.getInstance();
			return loader.isModLoaded("essential") || loader.isModLoaded("essential-container");
		}
		return false;
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}
}

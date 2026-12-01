package com.flintclient.legacy;

import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Anti-tamper gate for Flint's 1.8.9 mixins (the modern lines use {@code FlintMixinPlugin}). On an unverified launch with
 * enforcement on, none of Flint's 1.8.9 hooks are merged into Minecraft, so a copy run from another launcher gets none of
 * Flint's features — a clean stand-down with nothing left half-wired to throw. The verdict is computed once in
 * {@link FlintPreLaunch189} before any Minecraft class loads; here it is only read.
 */
public final class FlintLegacyMixinPlugin implements IMixinConfigPlugin {
	@Override
	public void onLoad(String mixinPackage) {
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		// A release built without Recap (FlintFeatures.RECAP) merges none of its hooks: no frame grab, no POV recorder, no cost.
		if (!com.flintclient.client.FlintFeatures.RECAP && com.flintclient.client.FlintFeatures.recapMixin(mixinClassName)) {
			return false;
		}
		// The Argentum renderer rewrites the world renderer's visibility walk and entity pass, which the 1.8.9 render speed-ups
		// hook (their calls aren't there, and the game would not start): with Argentum they stand down, its own renderer does that work.
		if (mixinClassName.endsWith(".WorldRendererPerfMixin") && net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("argentum")) {
			return false;
		}
		return com.flintclient.client.integrity.Integrity.active();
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

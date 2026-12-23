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
 * <p>Walksy Lib ({@code walksylib}): on Flint's main menu its toasts start below the menu's top bar (everywhere else, and
 * every toast it shows, exactly as Walksy Lib has them).
 *
 * <p>Xaero's mods ({@code xaerolib}, inside Xaero's Minimap and World Map): the small files they read from Xaero's server while
 * the game starts come from a copy Flint fetched ahead, so the render thread doesn't wait for the network ({@link XaeroOnline}).
 *
 * <p>Nothing here changes what another mod does or what its settings mean: every mod behaves as it does on plain Fabric
 * (owner, 1.0.8). Dynamic FPS's "no limit" read as "as when focused" and the hidden Walksy Lib update toast were removed for that.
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
		if (mixinClassName.contains(".BetterGuiScale")) {
			// Better GUI Scale (1.21.11): Flint reads its exact fraction and has it draw Flint screens straight to the window.
			return FabricLoader.getInstance().isModLoaded("betterguiscale");
		}
		if (mixinClassName.contains(".Xaero")) {
			// Xaero's mods (XaeroLib comes inside the Minimap and the World Map): their start-up files from Xaero's server are
			// fetched ahead (XaeroOnline).
			FabricLoader loader = FabricLoader.getInstance();
			return loader.isModLoaded("xaerolib") || loader.isModLoaded("xaerominimap") || loader.isModLoaded("xaerominimapfair")
				|| loader.isModLoaded("xaeroworldmap");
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

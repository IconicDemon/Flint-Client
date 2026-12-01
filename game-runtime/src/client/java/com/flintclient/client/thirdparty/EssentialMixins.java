package com.flintclient.client.thirdparty;

import com.flintclient.client.FlintClient;
import net.fabricmc.loader.api.FabricLoader;
import org.spongepowered.asm.mixin.Mixins;

/**
 * Flint's mixin config for Essential's own classes ({@code flintclient.essential.mixins.json}), added only once Essential's jar is
 * on the class path. Essential's mods-folder jar ({@code essential-container}) holds a loader that puts the real Essential jar on
 * the class path from its own pre-launch step and adds its mixin configs then; a config listed in Flint's {@code fabric.mod.json}
 * is read before that, finds none of Essential's classes and skips its mixins. So this one is added from Flint's pre-launch step
 * when Essential's classes are already there (Essential's step ran first), else from Flint's start-up, which comes after every
 * pre-launch step. Without Essential nothing is added; if the config can't be added, the Flint cape still wins in the skin itself
 * ({@code mixin/feature/PlayerSkinFlintFirstMixin}).
 */
public final class EssentialMixins {
	public static final String CONFIG = "flintclient.essential.mixins.json";
	/** A class of Essential's that the config's mixin targets. */
	private static final String PROBE = "gg/essential/cosmetics/PlayerWearableManager.class";
	private static boolean added;

	private EssentialMixins() {
	}

	/** {@code late}: Flint's start-up (every pre-launch step done); otherwise Flint's pre-launch step. */
	public static void register(boolean late) {
		if (added) {
			return;
		}
		try {
			FabricLoader loader = FabricLoader.getInstance();
			if (!loader.isModLoaded("essential-container") && !loader.isModLoaded("essential")) {
				return;
			}
			boolean there = EssentialMixins.class.getClassLoader().getResource(PROBE) != null;
			if (!there && !late) {
				return;
			}
			if (!there) {
				FlintClient.LOGGER.info("Flint: Essential is installed but its classes aren't loaded; its outfits stay as they are");
				added = true;
				return;
			}
			Mixins.addConfiguration(CONFIG);
			added = true;
			FlintClient.LOGGER.info("Flint: Essential found ({}); Flint's items come first on its outfits", late ? "start-up" : "pre-launch");
		} catch (RuntimeException | LinkageError e) {
			added = true;
			FlintClient.LOGGER.warn("Flint: couldn't add the Essential mixins; the Flint cape still wins in the skin", e);
		}
	}
}

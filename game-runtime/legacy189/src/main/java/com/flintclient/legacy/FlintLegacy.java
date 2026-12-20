package com.flintclient.legacy;

import com.flintclient.legacy.ui.Glyph;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;

/** Fabric's entry point: loads Flint's mods and settings, and starts reading the icon font and the main menu's artwork in the background. */
public final class FlintLegacy implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		// A first Play: the launcher may still be downloading Minecraft's assets (AssetGate); the window icon reads them next.
		com.flintclient.client.AssetGate.await();
		// Launch attestation (anti-tamper): report-only until a release turns enforcement on (Integrity.ENFORCE); with it on,
		// a launch that wasn't started by the Flint launcher stops here with Flint's features off.
		if (!com.flintclient.client.integrity.Integrity.active()) {
			org.apache.logging.log4j.LogManager.getLogger("Flint").warn("Flint: this launch was not verified; Flint's features are off for it.");
			return;
		}
		// The Store handoff is watched off the game thread (a blocked file stat there was a 255 ms frame on 1.21.11).
		com.flintclient.client.control.store.StoreHandoff.statInBackground();
		// So is the pack handoff (the Flint app installing packs while the game runs).
		com.flintclient.client.control.store.PackHandoff.statInBackground();
		// A standby game of Instant Swap steps back in the system before it loads anything.
		com.flintclient.client.module.social.InstantSwap.standbyStarting();
		Flint.init(FabricLoader.getInstance().getConfigDir());
		// Smart entity culling's switch (flint-performance.json) read now, not on the first frame that draws an entity.
		com.flintclient.legacy.mods.Culling189.enabled();
		// Recap (instant replay clips): the shared engine, as on every line; its encoder loads only when the buffer first starts.
		if (com.flintclient.client.FlintFeatures.RECAP) {
			com.flintclient.legacy.recap.Recap189.install(FabricLoader.getInstance().getGameDir(), FabricLoader.getInstance().getConfigDir().resolve("flintclient"));
		}
		Glyph.preload();
		// The menu shape atlas finds shapes without allocating and adds new ones into free space, uploaded once per frame part
		// (Frame.flush), as on the other lines (their atlasBatching module; 1.8.9 has no Performance Core): without it every new
		// shape rebuilt and re-uploaded the whole atlas, and each lookup allocated (the Right Shift menu opened in 233 ms).
		com.flintclient.client.render.MaskAtlas.useBatching(true);
		// POV of saved clips (Recap): 1.8.9's viewer.
		if (com.flintclient.client.FlintFeatures.RECAP) {
			com.flintclient.legacy.pov.PovViewer189.install();
		}
		// The main menu's artwork, decoded while the game starts.
		com.flintclient.client.ui.Backdrop.preload();
		GameFolders.start(FabricLoader.getInstance().getGameDir());
		try {
			// The main menu's partner listings and showcase, asked of the Flint app now, so the menu opens with them.
			com.flintclient.client.module.social.MenuFeeds feeds = com.flintclient.client.module.social.MenuFeeds.get();
			feeds.version("1.8.9");
			long now = System.currentTimeMillis();
			feeds.want(com.flintclient.client.module.social.MenuFeeds.Feed.PARTNERS, null, now);
			feeds.want(com.flintclient.client.module.social.MenuFeeds.Feed.SHOWCASE, null, now);
		} catch (RuntimeException | LinkageError e) {
			org.apache.logging.log4j.LogManager.getLogger("Flint").warn("Flint: couldn't ask the Flint app for the main menu's listings", e);
		}
	}
}

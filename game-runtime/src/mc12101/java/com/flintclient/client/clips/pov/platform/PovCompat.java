package com.flintclient.client.clips.pov.platform;

import com.flintclient.client.mixin.pov.PovLevelAccessor;
import net.minecraft.client.ClientRecipeBook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.stats.StatsCounter;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * What POV does differently on 1.21.1: the swing is LivingEntity's attackAnim fields, the level takes a profiler and no sea
 * level, the listener cookie has no load tracker, entities are created without a spawn reason, authlib 6's mutable profiles,
 * and the level swap goes through updateLevelInEngines (setLevel would show the loading screen).
 */
final class PovCompat {
	/** Whether this line has the after-world hook POV export copies frames at (PovExportMixin). */
	static final boolean EXPORT = true;

	private PovCompat() {
	}

	static float swing(LivingEntity e) {
		return e.swinging ? e.attackAnim : 0F;
	}

	static boolean swingOffhand(LivingEntity e) {
		return e.swingingArm == InteractionHand.OFF_HAND;
	}

	static void setSwing(LivingEntity e, float attack, boolean offhand) {
		e.swinging = attack > 0;
		e.swingingArm = offhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
		e.attackAnim = attack;
		e.oAttackAnim = attack;
	}

	static LocalPlayer player(Minecraft mc, ClientLevel level, ClientPacketListener listener) {
		return new LocalPlayer(mc, level, listener, new StatsCounter(), new ClientRecipeBook(), false, false);
	}

	static ClientLevel level(Minecraft mc, ClientPacketListener listener, ResourceKey<Level> dim, Holder<DimensionType> type, long seed, int sea) {
		return new ClientLevel(listener, new ClientLevel.ClientLevelData(Difficulty.NORMAL, false, false), dim, type, 16, 16, mc::getProfiler,
			mc.levelRenderer, false, seed);
	}

	static void setSelected(net.minecraft.world.entity.player.Inventory inv, int slot) {
		inv.selected = slot;
	}

	static int selected(net.minecraft.world.entity.player.Inventory inv) {
		return inv.selected;
	}

	/** Every section of the (restored) level rebuilt, as after a resource reload. */
	static void allChanged(Minecraft mc) {
		mc.levelRenderer.allChanged();
	}

	/** A loaded live chunk reported to the renderer again (it forgot the live world's chunks while the POV level was shown). */
	static void readyAgain(Minecraft mc, net.minecraft.client.multiplayer.ClientLevel live, int x, int z,
		net.minecraft.world.level.chunk.LevelChunk chunk) {
		mc.levelRenderer.onChunkLoaded(new net.minecraft.world.level.ChunkPos(x, z));
	}

	static boolean hudHidden(Minecraft mc) {
		return mc.options.hideGui;
	}

	static void setHudHidden(Minecraft mc, boolean hidden) {
		mc.options.hideGui = hidden;
	}

	static net.minecraft.client.gui.screens.Screen screen(Minecraft mc) {
		return mc.screen;
	}

	static void setScreen(Minecraft mc, net.minecraft.client.gui.screens.Screen screen) {
		mc.setScreen(screen);
	}

	static net.minecraft.client.telemetry.WorldSessionTelemetryManager telemetry() {
		return new net.minecraft.client.telemetry.WorldSessionTelemetryManager(net.minecraft.client.telemetry.TelemetryEventSender.DISABLED, false, null, null);
	}

	static String version() {
		return net.minecraft.SharedConstants.getCurrentVersion().getName();
	}

	static net.minecraft.client.multiplayer.CommonListenerCookie cookie(Minecraft mc, net.minecraft.core.RegistryAccess.Frozen registries,
		net.minecraft.world.flag.FeatureFlagSet features) {
		return new net.minecraft.client.multiplayer.CommonListenerCookie(mc.getGameProfile(), telemetry(), registries, features, null, null, null,
			java.util.Map.of(), null, false, java.util.Map.of(), net.minecraft.server.ServerLinks.EMPTY);
	}

	static net.minecraft.world.entity.Entity create(net.minecraft.world.entity.EntityType<?> type, ClientLevel level) {
		return type.create(level);
	}

	static com.mojang.authlib.GameProfile profile(java.util.UUID id, String name, String textures, String signature) {
		com.mojang.authlib.GameProfile profile = new com.mojang.authlib.GameProfile(id, name);
		if (textures != null) {
			profile.getProperties().put("textures", new com.mojang.authlib.properties.Property("textures", textures, signature));
		}
		return profile;
	}

	/** A profile's skin: the textures property's value and signature, or null. */
	static String[] textures(com.mojang.authlib.GameProfile profile) {
		for (com.mojang.authlib.properties.Property p : profile.getProperties().get("textures")) {
			return new String[] {p.value(), p.signature()};
		}
		return null;
	}

	static void setLevel(Minecraft mc, ClientLevel level) {
		mc.level = level;
		((PovLevelAccessor) mc).flint$updateLevelInEngines(level);
	}

	/** The camera player's view bobbing (PovBob): both halves of each pair set, so the live partial tick changes nothing. */
	static void setBob(net.minecraft.world.entity.Entity e, float walk, float bob) {
		if (e instanceof net.minecraft.world.entity.player.Player p) {
			p.walkDist = walk;
			p.walkDistO = walk;
			p.bob = bob;
			p.oBob = bob;
		}
	}

	/** Another player's position and view as the server last sent them (the target the client eases toward). */
	static boolean cameraTarget(net.minecraft.world.entity.Entity e, double[] out) {
		out[0] = e.lerpTargetX();
		out[1] = e.lerpTargetY();
		out[2] = e.lerpTargetZ();
		out[3] = e.lerpTargetYRot();
		out[4] = e.lerpTargetXRot();
		return true;
	}

	static void walkReset(LivingEntity e) {
		e.walkAnimation.setSpeed(0F);
	}

	/** One tick of Minecraft's walk cycle (1.21.1: no baby scale yet). */
	static void walkStep(LivingEntity e, float movement) {
		e.walkAnimation.update(movement, 0.4F);
	}

	// ---- true-resolution export: the frames are drawn offscreen at the export's own size (no upscale, no window size) ----

	private static int exportSavedW;
	private static int exportSavedH;
	private static boolean exportResized;

	/** An export starts: the main render target is drawn at {@code w} x {@code h} for its frames (the copy is then 1:1). */
	static void exportTargetBegin(int w, int h) {
		var t = com.flintclient.client.compat.McCompat.mainRenderTarget();
		if (t == null || exportResized) {
			return;
		}
		exportSavedW = t.width;
		exportSavedH = t.height;
		exportResized = true;
		if (t.width != w || t.height != h) {
			t.resize(w, h, Minecraft.ON_OSX);
		}
		com.flintclient.client.FlintClient.LOGGER.info("Flint: POV export draws offscreen at {}x{} (window {}x{})", w, h, exportSavedW, exportSavedH);
	}

	/**
	 * Before each export frame: the main render target is the export's size (a window resize or fullscreen during the export
	 * makes Minecraft size it to the window again; the export's frames stay at the export's size).
	 */
	static void exportTargetEnsure(int w, int h) {
		if (!exportResized) {
			return;
		}
		var t = com.flintclient.client.compat.McCompat.mainRenderTarget();
		if (t != null && (t.width != w || t.height != h)) {
			t.resize(w, h, Minecraft.ON_OSX);
		}
	}

	/** The export ended (or was cancelled): the main render target is the window's size again. */
	static void exportTargetEnd() {
		if (!exportResized) {
			return;
		}
		exportResized = false;
		var t = com.flintclient.client.compat.McCompat.mainRenderTarget();
		// The window's size now (it may have been resized, or gone fullscreen, during the export), as Minecraft sizes it.
		var window = Minecraft.getInstance().getWindow();
		int savedW = Math.max(1, window.getWidth());
		int savedH = Math.max(1, window.getHeight());
		if (t != null && (t.width != savedW || t.height != savedH)) {
			t.resize(savedW, savedH, Minecraft.ON_OSX);
		}
	}
}

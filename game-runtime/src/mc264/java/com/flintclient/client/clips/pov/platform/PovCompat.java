package com.flintclient.client.clips.pov.platform;

import com.flintclient.client.mixin.pov.PovHudAccessor;
import com.flintclient.client.mixin.pov.PovLivingAccessor;
import com.flintclient.client.mixin.pov.PovSwingAccessor;
import net.minecraft.client.ClientRecipeBook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.chat.ChatAbilities;
import net.minecraft.client.player.ItemActivation;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.stats.StatsCounter;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;

/** What POV does differently per 26.x line (26.3: the swing lives in SwingState; the player takes an ItemActivation). */
final class PovCompat {
	/** Whether this line has the after-world hook POV export copies frames at (PovExportMixin). */
	static final boolean EXPORT = true;

	private PovCompat() {
	}

	/** The swing's progress (0 when not swinging). */
	static float swing(LivingEntity e) {
		PovSwingAccessor s = (PovSwingAccessor) ((PovLivingAccessor) e).flint$swingState();
		return s.flint$swing() == null ? 0F : s.flint$animation();
	}

	static boolean swingOffhand(LivingEntity e) {
		LivingEntity.SwingDescription d = ((PovSwingAccessor) ((PovLivingAccessor) e).flint$swingState()).flint$swing();
		return d != null && d.hand() == InteractionHand.OFF_HAND;
	}

	static void setSwing(LivingEntity e, float attack, boolean offhand) {
		PovSwingAccessor swing = (PovSwingAccessor) ((PovLivingAccessor) e).flint$swingState();
		if (attack > 0) {
			InteractionHand hand = offhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
			ItemStack held = e.getItemInHand(hand);
			SwingAnimation anim = held.getOrDefault(DataComponents.ATTACK_ANIMATION, SwingAnimation.DEFAULT);
			swing.flint$setSwing(new LivingEntity.SwingDescription(hand, anim, 6));
		} else {
			swing.flint$setSwing(null);
		}
		swing.flint$setAnimation(attack);
		swing.flint$setOldAnimation(attack);
	}

	static LocalPlayer player(Minecraft mc, ClientLevel level, ClientPacketListener listener) {
		return new LocalPlayer(mc, level, listener, new StatsCounter(), new ClientRecipeBook(), Input.EMPTY, false, ChatAbilities.NO_RESTRICTIONS,
			new ItemActivation());
	}

	static ClientLevel level(Minecraft mc, ClientPacketListener listener, ResourceKey<Level> dim, Holder<DimensionType> type, long seed, int sea) {
		return new ClientLevel(listener, new ClientLevel.ClientLevelData(Difficulty.NORMAL, false, false), dim, type, 16, 16, mc.levelExtractor,
			sea); // 26.4 dropped the debug flag and the biome zoom seed (no BiomeManager any more)
	}

	/** Every section of the (restored) level rebuilt, as after a resource reload. */
	static void allChanged(Minecraft mc) {
		mc.levelExtractor.allChanged();
	}

	/** A loaded live chunk reported to the renderer again (it forgot the live world's chunks while the POV level was shown). */
	static void readyAgain(Minecraft mc, net.minecraft.client.multiplayer.ClientLevel live, int x, int z,
		net.minecraft.world.level.chunk.LevelChunk chunk) {
		var cache = live.getChunkSource();
		cache.addedLoadedChunks().add(net.minecraft.world.level.ChunkPos.pack(x, z));
		var sections = chunk.getSections();
		for (int i = 0; i < sections.length; i++) {
			if (sections[i] != null && sections[i].hasOnlyAir()) {
				cache.addedEmptySections().add(net.minecraft.core.SectionPos.asLong(x, chunk.getMinSectionY() + i, z));
			}
		}
	}

	static boolean hudHidden(Minecraft mc) {
		return ((PovHudAccessor) mc.gui.hud).flint$hidden();
	}

	static void setHudHidden(Minecraft mc, boolean hidden) {
		((PovHudAccessor) mc.gui.hud).flint$setHidden(hidden);
	}

	static net.minecraft.client.gui.screens.Screen screen(Minecraft mc) {
		return mc.gui.screen();
	}

	static void setScreen(Minecraft mc, net.minecraft.client.gui.screens.Screen screen) {
		mc.gui.setScreen(screen);
	}

	static net.minecraft.client.telemetry.WorldSessionTelemetryManager telemetry() {
		return new net.minecraft.client.telemetry.WorldSessionTelemetryManager(net.minecraft.client.telemetry.TelemetryEventSender.DISABLED, false, null, null, null);
	}

	static String version() {
		return net.minecraft.SharedConstants.getCurrentVersion().name();
	}

	static net.minecraft.client.multiplayer.CommonListenerCookie cookie(Minecraft mc, net.minecraft.core.RegistryAccess.Frozen registries,
		net.minecraft.world.flag.FeatureFlagSet features) {
		return new net.minecraft.client.multiplayer.CommonListenerCookie(new net.minecraft.client.multiplayer.LevelLoadTracker(), mc.getGameProfile(),
			telemetry(), registries, features, null, null, null, java.util.Map.of(), null, java.util.Map.of(), net.minecraft.server.ServerLinks.EMPTY,
			java.util.Map.of(), false, net.minecraft.commands.SuggestionBox.EMPTY);
	}

	static net.minecraft.world.entity.Entity create(net.minecraft.world.entity.EntityType<?> type, ClientLevel level) {
		return type.create(level, net.minecraft.world.entity.EntitySpawnReason.LOAD);
	}

	static com.mojang.authlib.GameProfile profile(java.util.UUID id, String name, String textures, String signature) {
		com.mojang.authlib.properties.PropertyMap props = textures == null ? com.mojang.authlib.properties.PropertyMap.EMPTY
			: new com.mojang.authlib.properties.PropertyMap(com.google.common.collect.ImmutableMultimap.of("textures",
				new com.mojang.authlib.properties.Property("textures", textures, signature)));
		return new com.mojang.authlib.GameProfile(id, name, props);
	}

	/** A profile's skin: the textures property's value and signature, or null. */
	static String[] textures(com.mojang.authlib.GameProfile profile) {
		for (com.mojang.authlib.properties.Property p : profile.properties().get("textures")) {
			return new String[] {p.value(), p.signature()};
		}
		return null;
	}

	static void setLevel(Minecraft mc, ClientLevel level) {
		mc.setLevel(level);
	}

	/** The camera player's view bobbing (PovBob): both halves of each pair set, so the live partial tick changes nothing. */
	static void setBob(net.minecraft.world.entity.Entity e, float walk, float bob) {
		if (e instanceof net.minecraft.client.player.AbstractClientPlayer p) {
			com.flintclient.client.mixin.pov.PovAvatarAccessor s = (com.flintclient.client.mixin.pov.PovAvatarAccessor) p.avatarState();
			s.flint$setWalkDist(walk);
			s.flint$setWalkDistO(walk);
			s.flint$setBob(bob);
			s.flint$setBobO(bob);
		}
	}

	/** Another player's position and view as the server last sent them (the target the client eases toward). */
	static boolean cameraTarget(net.minecraft.world.entity.Entity e, double[] out) {
		net.minecraft.world.entity.InterpolationHandler h = e.getInterpolation();
		if (h == null) {
			return false;
		}
		net.minecraft.core.PositionAndRotation target = h.target(); // 26.3: the target as one value
		if (target == null) {
			return false;
		}
		net.minecraft.world.phys.Vec3 p = target.position();
		out[0] = p.x;
		out[1] = p.y;
		out[2] = p.z;
		out[3] = target.yRot();
		out[4] = target.xRot();
		return true;
	}

	static void walkReset(LivingEntity e) {
		e.walkAnimation.stop();
	}

	/** One tick of Minecraft's walk cycle (LivingEntity.calculateEntityAnimation). */
	static void walkStep(LivingEntity e, float movement) {
		e.walkAnimation.update(movement, 0.4F, e.isBaby() ? 3F : 1F);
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
			t.resize(w, h);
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
			t.resize(w, h);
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
			t.resize(savedW, savedH);
		}
	}
}

package com.flintclient.client.clips.pov.platform;

import com.flintclient.client.mixin.pov.PovGameModeAccessor;
import com.flintclient.client.FlintClient;
import com.flintclient.client.clips.pov.PovExport;
import com.flintclient.client.clips.pov.PovTimeline;
import com.flintclient.client.clips.pov.PovViewer;
import com.flintclient.client.clips.pov.PovWorld;
import com.flintclient.client.control.feature.clips.ClipService;
import com.flintclient.client.control.feature.clips.ClipSettings;
import com.flintclient.client.control.feature.clips.Clips;
import com.flintclient.client.control.feature.clips.FrameSink;
import com.flintclient.client.mixin.pov.PovListenerAccessor;
import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.DoubleConsumer;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.Connection;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * Minecraft 26.3's POV viewer: a clip re-rendered from its sidecars in a separate, client-only world.
 *
 * <p>The saved chunks are fed, as the chunk-with-light packets they were saved as, into a packet listener of the viewer's own
 * (no connection) that owns a new {@link ClientLevel}; the clip's block changes are rolled back to its start and replayed with
 * the clock. Everyone recorded is a copy in that level (players with their recorded skins, mobs and items with their
 * recorded metadata and equipment), placed every frame from the timeline, never ticked. The camera is the chosen one's eyes.
 * Like ReplayMod's and Flashback's playback, the game's level is swapped for the viewer's while it is open; the live world
 * (or the title screen) comes back as it was on Back. The live world itself is never written to.
 */
public final class Mc263PovViewer {
	/**
	 * The watched player's HUD (puppet LocalPlayer, see Session.puppetIn): your own POV shows your recorded hotbar, food, XP and
	 * selected slot; an opponent's hides food and XP (a server never sends them); armour comes from the recorded armour items.
	 */
	static final boolean HUD_IN_POV = true;
	/** Other players' POV camera from the server's targets (PovTimeline.camera); off = the pose as the recording client smoothed it (QA compares both). */
	static volatile boolean serverCamera = true;

	/** QA: the other-player camera from the server targets (true) or from the smoothed pose (false). */
	public static String qaServerCamera(String on) {
		serverCamera = Boolean.parseBoolean(on);
		return "serverCamera=" + serverCamera;
	}

	private static final EquipmentSlot[] SLOTS = {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND, EquipmentSlot.FEET, EquipmentSlot.LEGS,
		EquipmentSlot.CHEST, EquipmentSlot.HEAD};
	private static Session session;

	private Mc263PovViewer() {
	}

	public static boolean active() {
		return session != null;
	}

	public static boolean isPovLevel(Level level) {
		Session s = session;
		return s != null && s.level != null && level == s.level;
	}

	public static PlayerInfo playerInfo(UUID id) {
		Session s = session;
		return s == null ? null : s.infos.get(id);
	}

	static Session session() {
		return session;
	}

	/** {@link PovViewer.Impl}: reads the sidecars on a worker, then builds the world on the game thread behind a loading bar. */
	public static boolean open(Path folder, String whoKey, double seconds, DoubleConsumer onBack) {
		Minecraft mc = Minecraft.getInstance();
		if (session != null) {
			return false;
		}
		Session s = new Session(folder, whoKey, seconds, onBack);
		session = s;
		PovScreen screen = new PovScreen(s);
		s.screen = screen;
		s.returnTo = PovCompat.screen(mc);
		PovCompat.setScreen(mc, screen);
		CompletableFuture.supplyAsync(() -> {
			try {
				return new Object[] {PovTimeline.read(folder.resolve(PovViewer.TIMELINE)), PovWorld.read(folder.resolve(PovViewer.WORLD))};
			} catch (Exception e) {
				throw new RuntimeException(e);
			}
		}).whenCompleteAsync((files, error) -> {
			if (session != s) {
				return;
			}
			if (error != null) {
				s.fail("This clip's POV data can't be read.", error);
				return;
			}
			try {
				s.build(mc, (PovTimeline) files[0], (PovWorld) files[1]);
			} catch (RuntimeException e) {
				s.fail("This clip's POV couldn't be rebuilt.", e);
			}
		}, mc);
		return true;
	}

	/** Each client tick while open (the recorder pauses). */
	static void tick() {
		Session s = session;
		if (s == null || s.level == null) {
			return;
		}
		s.puppetOut(); // never left in across a tick (a frame that threw before its end)
		if (s.puppet != null && s.puppetSrc != null) {
			try {
				((com.flintclient.client.mixin.pov.PovLivingAccessor) s.puppet).flint$setAttackStrengthTicker(s.attackTicker()); // since the last click: the hand dips and comes back up as when playing
				((com.flintclient.client.mixin.pov.PovLivingAccessor) s.puppet).flint$setItemSwapTicker(1000);
			} catch (RuntimeException e) {
				// no hand this tick
			}
		}
		Minecraft mc = Minecraft.getInstance();
		if (s.wantSegment >= 0 && s.wantSegment != s.segment && mc.level == s.level) {
			s.switchSegment(mc);
			if (s.level == null) {
				return;
			}
		}
		if (mc.level != s.level || s.liveGone(mc)) {
			// Something replaced the world under the viewer (a server dimension change, a disconnect, a kick): leave cleanly.
			s.close(false);
			return;
		}
		if (s.liveLevel != null && s.swapped) {
			// On a server the live player keeps living while you watch: its level is ticked here (the viewer's level is the
			// game's), with the camera handed back for the tick so the player's own movement and status packets go out as
			// usual. Without this the server saw a frozen player (vanilla kicks a floating one: "Flying is not enabled").
			Entity cam = mc.getCameraEntity();
			mc.setCameraEntity(mc.player);
			try {
				s.liveLevel.tickEntities();
			} catch (RuntimeException e) {
				FlintClient.LOGGER.warn("Flint: the live world's tick under POV failed", e);
			} finally {
				if (cam != null && cam != mc.player) {
					mc.setCameraEntity(cam);
				}
			}
		}
	}

	/** Each frame before the world is drawn: the clip time's blocks, people and camera. */
	/** Saved chunks fed within this many chunks of the cache's centre (the cache keeps 16). */
	private static final int CHUNKS_KEPT = 14;

	public static void frame() {
		PovViewer.viewing = session != null;
		if (session == null) {
			Mc263Pov.lookFrame();
		}
		Session s = session;
		if (s != null && s.level != null && (Minecraft.getInstance().level != s.level || s.liveGone(Minecraft.getInstance()))) {
			// The connection went (kick, disconnect) between ticks: close before this frame reads a player that is gone.
			s.close(false);
			return;
		}
		if (s != null && s.level != null) {
			try {
				s.place(s.time());
				s.puppetIn();
			} catch (RuntimeException e) {
				s.puppetOut();
				s.fail("POV playback stopped.", e);
			}
		}
	}

	/** Whether the POV viewer is open (the live chat, titles and boss bars stay out of it). */
	public static boolean viewerOpen() {
		return session != null;
	}

	/** Whether the HUD hides food and XP now (an opponent's POV: the server never sent them). */
	public static boolean hidesFoodXp() {
		Session s = session;
		return s != null && s.puppetOn && s.hideFoodXp;
	}

	/** After the frame is extracted: the live player is the game's player again. */
	public static void frameEnd() {
		Session s = session;
		if (s != null) {
			s.puppetOut();
		}
	}

	/** True while the viewer's own controls are drawn over an export frame that was already copied. */
	public static boolean controlsPass;

	/** An export frame draws the world and the watched player's HUD (hotbar, hearts, crosshair...) without the viewer's controls. */
	public static boolean hideControls() {
		Session s = session;
		return s != null && s.sink != null && !controlsPass;
	}

	/**
	 * After the GUI is drawn (the world and the HUD, the controls left out): an export copies the frame here; true when the
	 * viewer's controls must now be drawn over it for the window.
	 */
	public static boolean afterGui() {
		Session s = session;
		if (s == null || s.sink == null) {
			return false;
		}
		s.exportFrame();
		return true;
	}

	/** Whether this line can export POVs now (the clip engine is up and installed its frame copy). */
	public static boolean canExport() {
		return PovCompat.EXPORT && Clips.service() != null && PovExport.grabber != null;
	}

	/** QA: the main render target and window sizes now (the export puts the target back to the window size). */
	public static String qaTargetSize() {
		var t = com.flintclient.client.compat.McCompat.mainRenderTarget();
		var w = Minecraft.getInstance().getWindow();
		return "target " + (t == null ? "none" : t.width + "x" + t.height) + " window " + w.getWidth() + "x" + w.getHeight() + " gui " + w.getGuiScaledWidth() + "x" + w.getGuiScaledHeight();
	}

	/** QA: exports the open POV as the Export button does: the Recap card's resolution (height), the window's aspect. */
	public static String qaExportCard(String file, int fps) {
		Session s = session;
		var service = Clips.service();
		if (s == null || s.level == null || service == null) {
			return "no session";
		}
		Minecraft mc = Minecraft.getInstance();
		int ww = Math.max(2, mc.getWindow().getWidth());
		int wh = Math.max(2, mc.getWindow().getHeight());
		ClipSettings.Resolution res = service.settings().resolution();
		int h = (res == null || res.height <= 0 ? wh : res.height) & ~1;
		int w = (int) Math.round(h * (double) ww / wh) & ~1;
		return s.startExport(Path.of(file), w, h, fps);
	}

	/** QA: exports the open POV to a file (fps, width, height). */
	public static String qaExport(String file, int fps, int width) {
		Session s = session;
		if (s == null || s.level == null) {
			return "no session";
		}
		return s.startExport(Path.of(file), width, width * 9 / 16 / 2 * 2, fps);
	}

	/** Closes the viewer and gives the clip time back (Back, Esc). */
	public static void close() {
		Session s = session;
		if (s != null) {
			s.close(true);
		}
	}

	// ---- QA ----

	/** QA: opens a folder's POV: whoKey "local" (you), "other" (the first other living one), or a timeline key. */
	public static String qaOpen(String folder, String who, int seconds) {
		Path f = Path.of(folder);
		String key = who;
		for (PovViewer.Who w : PovViewer.players(f)) {
			if (who.equals("local") && w.local() || who.equals("other") && !w.local()) {
				key = w.key();
				break;
			}
		}
		return "open " + key + " -> " + PovViewer.open(f, key, seconds, t -> FlintClient.LOGGER.info("Flint: POV back at {} s", t));
	}

	/** QA: opens the newest saved clip (in Recap's library, {@code <game>/flint/clips}) that carries POV data. */
	public static String qaOpenLatest(String who, int seconds) {
		Path clips = Minecraft.getInstance().gameDirectory.toPath().resolve("flint").resolve("clips");
		try (var list = java.nio.file.Files.list(clips)) {
			Path newest = list.filter(PovViewer::has).max(java.util.Comparator.comparingLong(p -> p.resolve(PovViewer.WORLD).toFile().lastModified()))
				.orElse(null);
			return newest == null ? "no clip with POV data in " + clips : qaOpen(newest.toString(), who, seconds);
		} catch (java.io.IOException e) {
			return "no clips folder: " + e;
		}
	}

	/** QA: play from the current time. */
	public static String qaPlay() {
		Session s = session;
		if (s == null) {
			return "no session";
		}
		s.base = s.time();
		s.baseNanos = System.nanoTime();
		s.playing = true;
		return "playing from " + s.base;
	}

	/** QA: the named copy's walk-cycle position as drawn now (live partial tick) and the replay time. */
	public static String qaWalk(String who) {
		Session s = session;
		if (s == null || s.timeline == null) {
			return "no session";
		}
		for (PovTimeline.Actor a : s.timeline.actors) {
			if (PovViewer.displayName(a.name).equals(who) && s.entities.get(a.key) instanceof LivingEntity living) {
				float lp = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true);
				return String.format(java.util.Locale.ROOT, "walk %s t=%.3f pos=%.4f speed=%.4f yaw=%.2f", who, s.time(), living.walkAnimation.position(lp),
					living.walkAnimation.speed(lp), living.getYRot());
			}
		}
		return "nobody " + who;
	}

	public static String qaSwitch(String who) {
		Session s = session;
		if (s == null || s.timeline == null) {
			return "no session";
		}
		for (PovTimeline.Actor a : s.timeline.actors) {
			if (who.equals("local") && a.local || who.equals("other") && !a.local && a.living() || a.key.equals(who) || a.type.equals(who)
				|| PovViewer.displayName(a.name).equals(who)) {
				s.watch(a.key);
				return "watching " + PovViewer.displayName(a.name);
			}
		}
		return "nobody " + who;
	}

	/** QA: to {@code tenths} tenths of a second before the clip's end, paused (frame checks against the clip's video, ffmpeg -sseof). */
	public static String qaSeekFromEnd(int tenths) {
		Session s = session;
		if (s == null || s.timeline == null) {
			return "no session";
		}
		s.seek(Math.max(0, s.timeline.seconds() - tenths / 10.0));
		s.playing = false;
		return "at " + s.time() + " of " + s.timeline.seconds();
	}

	public static String qaSeek(int tenths) {
		Session s = session;
		if (s == null) {
			return "no session";
		}
		s.seek(tenths / 10.0);
		s.playing = false;
		return "at " + s.time();
	}

	public static String qaState() {
		Session s = session;
		if (s == null) {
			return "closed";
		}
		Minecraft mc = Minecraft.getInstance();
		Entity cam = mc.getCameraEntity();
		return "t=" + s.time() + " watching=" + s.watching + " level=" + (mc.level == s.level) + " camera=" + (cam == null ? null
			: cam.getName().getString() + "@" + cam.blockPosition()) + " entities=" + s.entities.size() + " chunks=" + (s.world == null ? 0
			: s.world.chunks.size()) + " error=" + s.error + " export=" + (s.sink != null ? Math.round(s.exportProgress() * 100) + "%" : "-") + " status=" + s.exportStatus + " canExport=" + canExport();
	}

	/** One open viewer. */
	static final class Session {
		final Path folder;
		final DoubleConsumer onBack;
		String watching;
		PovScreen screen;
		net.minecraft.client.gui.screens.Screen returnTo;
		PovTimeline timeline;
		PovWorld world;
		RegistryAccess.Frozen registries;
		ClientPacketListener listener;
		ClientLevel level;
		final Map<UUID, PlayerInfo> infos = new HashMap<>();
		final Map<String, Entity> entities = new HashMap<>();
		final Map<String, PovTimeline.Pose> poses = new HashMap<>();

		/** The watched player's attack cooldown ticks now (since the last click), or charged when none is in the clip. */
		int attackTicker() {
			PovTimeline.Pose pose = poses.get(watching);
			int since = pose == null || timeline == null ? -1 : PovTimeline.ticksSinceSwing(timeline.actor(watching), pose.tick);
			return since < 0 ? 1000 : since;
		}
		/** The watched player's view bobbing and arm sway, stepped per recorded tick; and the replay's moment inside it. */
		final Map<String, com.flintclient.client.clips.pov.PovBob> bobs = new HashMap<>();
		float bobF;
		/** The watched player's hand height (PovHand), and each encoded main-hand item's attack cooldown in ticks. */
		final com.flintclient.client.clips.pov.PovHand hand = new com.flintclient.client.clips.pov.PovHand();
		final Map<String, Double> cooldowns = new HashMap<>();

		/** Two encoded stacks are the same item (durability or other data aside): no swap dip between them. */
		boolean sameItemType(String x, String y) {
			if (x.equals(y)) {
				return true;
			}
			if (x.isEmpty() || y.isEmpty()) {
				return false;
			}
			return itemOf(x) == itemOf(y);
		}

		final Map<String, net.minecraft.world.item.Item> itemTypes = new HashMap<>();

		net.minecraft.world.item.Item itemOf(String encoded) {
			return itemTypes.computeIfAbsent(encoded, e -> Mc263Pov.decodeItem(registries, e).getItem());
		}

		double cooldownTicks(String encoded) {
			return cooldowns.computeIfAbsent(encoded, e -> {
				net.minecraft.world.item.ItemStack stack = e.isEmpty() ? net.minecraft.world.item.ItemStack.EMPTY : Mc263Pov.decodeItem(registries, e);
				String path = stack.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
				return 20.0 / com.flintclient.client.clips.pov.PovHand.attackSpeed(path);
			});
		}
		final Map<String, Integer> appliedTick = new HashMap<>();
		final Map<String, String[]> appliedItems = new HashMap<>();
		final Map<String, String> appliedMeta = new HashMap<>();
		List<PovWorld.Change> during = List.of();
		List<PovWorld.Event> times = List.of();
		/** Your view's yaw/pitch per rendered frame (recorded by clock time), for your own POV's camera. */
		final List<PovWorld.Event> looks = new ArrayList<>();
		private int lookAt;

		/** Your recorded view at a playback moment: the frames around its clock time, interpolated (angles the short way). */
		private boolean look(double ms, PovTimeline.Pose p) {
			if (looks.isEmpty()) {
				return false;
			}
			long wall = timeline.wallMs(ms);
			int n = looks.size();
			if (lookAt >= n || looks.get(lookAt).epochMs > wall) {
				lookAt = 0;
			}
			while (lookAt + 1 < n && looks.get(lookAt + 1).epochMs <= wall) {
				lookAt++;
			}
			PovWorld.Event a = looks.get(lookAt);
			PovWorld.Event b = lookAt + 1 < n ? looks.get(lookAt + 1) : a;
			if (wall < a.epochMs - 200 || wall > b.epochMs + 200) {
				return false; // no frame near this moment
			}
			java.nio.ByteBuffer ba = java.nio.ByteBuffer.wrap(a.data);
			java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(b.data);
			float ya = Float.intBitsToFloat(ba.getInt());
			float pa = Float.intBitsToFloat(ba.getInt());
			float yb = Float.intBitsToFloat(bb.getInt());
			float pb = Float.intBitsToFloat(bb.getInt());
			float f = b.epochMs == a.epochMs ? 0F : (float) Math.max(0, Math.min(1, (wall - a.epochMs) / (double) (b.epochMs - a.epochMs)));
			p.yaw = PovTimeline.lerpDegrees(ya, yb, f);
			p.headYaw = p.yaw;
			p.pitch = pa + (pb - pa) * f;
			return true;
		}
		int applied;
		String error;
		// Export (offline re-render): one video frame per rendered frame.
		FrameSink sink;
		int exportFps;
		int exportIndex;
		int exportTotal;
		int exportW;
		int exportH;
		int savedFpsLimit;
		boolean savedVsync;
		/** The last export's outcome for the bar ("" none, else a sentence). */
		String exportStatus = "";
		// Clock.
		boolean playing = true;
		double base;
		long baseNanos = System.nanoTime();
		double speed = 1;
		// The game's state before the viewer, put back on close.
		ClientLevel liveLevel;
		LocalPlayer ownPlayer;
		Entity liveCamera;
		CameraType cameraType;
		boolean hudHidden;
		boolean swapped;

		Session(Path folder, String whoKey, double seconds, DoubleConsumer onBack) {
			this.folder = folder;
			this.watching = whoKey;
			this.base = Math.max(0, seconds);
			this.onBack = onBack;
		}

		double duration() {
			return timeline == null ? 0 : timeline.seconds();
		}

		double time() {
			if (sink != null) {
				return Math.min(duration(), PovExport.timeOf(exportIndex, exportFps));
			}
			if (playing) {
				double t = base + (System.nanoTime() - baseNanos) / 1e9 * speed;
				if (t >= duration()) {
					base = duration();
					playing = false;
					return base;
				}
				return t;
			}
			return base;
		}

		void setPlaying(boolean play) {
			base = time();
			baseNanos = System.nanoTime();
			if (play && base >= duration()) {
				base = 0;
			}
			playing = play;
		}

		void seek(double seconds) {
			base = Math.max(0, Math.min(duration(), seconds));
			baseNanos = System.nanoTime();
		}

		String watchingName() {
			PovTimeline.Actor a = timeline == null ? null : timeline.actor(watching);
			return a == null ? "" : PovViewer.displayName(a.name);
		}

		void watch(String key) {
			Entity e = entities.get(key);
			if (e != null) {
				watching = key;
				Minecraft.getInstance().setCameraEntity(e);
				// A player's POV plays like playing: HUD and first-person hand (drawn from the puppet below); a mob's stays clean.
				PovCompat.setHudHidden(Minecraft.getInstance(), !(HUD_IN_POV && e instanceof net.minecraft.world.entity.player.Player));
			}
		}

		// ---- The watched player's HUD: a puppet LocalPlayer stands in for the game's player while a frame is extracted, so
		// Minecraft's own HUD (hotbar, hearts) draws the watched player as recorded (like Flashback, whose replay LocalPlayer copies
		// the spectated player). Only recorded state is copied: held items, armour, health, swing; no invented hotbar slots.
		// Not yet: the first-person hand (Minecraft draws it only with its player as the camera), recorded food/XP/selected slot.
		LocalPlayer puppet;
		LocalPlayer heldPlayer;
		boolean puppetOn;

		void puppetIn() {
			Minecraft mc = Minecraft.getInstance();
			Entity e = entities.get(watching);
			if (!HUD_IN_POV || puppetOn || !(e instanceof net.minecraft.world.entity.player.Player src) || listener == null || mc.player == null) {
				return;
			}
			if (puppet == null) {
				puppet = PovCompat.player(mc, level, listener);
				puppet.setId(999_998);
			}
			LocalPlayer p = puppet;
			if (!p.getUUID().equals(src.getUUID())) {
				p.setUUID(src.getUUID()); // the arm wears the watched player's recorded skin (PovPlayerInfoMixin looks it up by UUID)
			}
			p.setPos(src.getX(), src.getY(), src.getZ());
			p.setYRot(src.getYRot());
			p.setXRot(src.getXRot());
			p.setOldPosAndRot();
			com.flintclient.client.clips.pov.PovBob armBob = bobs.get(watching);
			p.yBob = p.yBobO = armBob != null ? armBob.yBob(bobF, src.getYRot()) : src.getYRot();
			p.xBob = p.xBobO = armBob != null ? armBob.xBob(bobF) : src.getXRot();
			PovTimeline.Pose hudPose = poses.get(watching);
			hudState(p, timeline.actor(watching), hudPose == null ? 0 : hudPose.tick);
			for (EquipmentSlot slot : SLOTS) {
				net.minecraft.world.item.ItemStack want = src.getItemBySlot(slot);
				if (p.getItemBySlot(slot) != want) {
					p.setItemSlot(slot, want);
				}
			}
			p.setHealth(src.getHealth());
			p.setAbsorptionAmount(src.getAbsorptionAmount());
			p.hurtTime = src.hurtTime;
			p.hurtDuration = src.hurtDuration;
			p.setShiftKeyDown(src.isShiftKeyDown());
			p.setSprinting(src.isSprinting());
			PovTimeline.Pose pose = poses.get(watching);
			if (pose != null) {
				PovCompat.setSwing(p, pose.attack, (pose.flags & 128) != 0);
			}
			// The first-person hand: the watched player's items at the replay's moment, heights stepped per recorded tick (PovHand)
			// and both halves set, so the live game's tick and partial tick don't move it (it shook against the replay).
			com.flintclient.client.mixin.pov.PovHandsAccessor fp = (com.flintclient.client.mixin.pov.PovHandsAccessor) p.firstPersonHandsAndItems();
			fp.flint$setMainHandItem(p.getMainHandItem());
			fp.flint$setOffHandItem(p.getOffhandItem());
			float mainH = hand.main(bobF);
			float offH = hand.off(bobF);
			fp.flint$setMainHandHeight(mainH);
			fp.flint$setOMainHandHeight(mainH);
			fp.flint$setOffHandHeight(offH);
			fp.flint$setOOffHandHeight(offH);
			// The attack cooldown as on the watched player's screen: restarted by each click, so the crosshair's attack indicator
			// and the lowered hand refill as they did.
			((com.flintclient.client.mixin.pov.PovLivingAccessor) p).flint$setAttackStrengthTicker(attackTicker());
			p.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR).setBaseValue(armour(p));
			// Minecraft's HUD reads the hotbar, food and armour from the camera's player (the watched copy) and the XP from the
			// game's player (the puppet): both carry the same recorded state.
			var pi = p.getInventory();
			var si = src.getInventory();
			si.setSelectedSlot(pi.getSelectedSlot());
			for (int i = 0; i < 9; i++) {
				if (si.getItem(i) != pi.getItem(i)) {
					si.setItem(i, pi.getItem(i));
				}
			}
			src.getFoodData().setFoodLevel(p.getFoodData().getFoodLevel());
			src.getFoodData().setSaturation(p.getFoodData().getSaturationLevel());
			src.experienceLevel = p.experienceLevel;
			src.experienceProgress = p.experienceProgress;
			src.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR).setBaseValue(p.getArmorValue());
			p.setPose(src.getPose());
			// The HUD's vignette follows the light at the camera, which the viewer's re-sent chunks don't light like a live
			// world: left alone it darkened the whole POV, so it is held off (0 = no darkening).
			mc.gui.hud.vignetteBrightness = 0F;
			if (mc.gameMode != null) {
				PovGameModeAccessor gm = (PovGameModeAccessor) mc.gameMode;
				heldMode = gm.flint$mode();
				gm.flint$setMode(watchedMode);
			}
			heldPlayer = mc.player;
			puppetSrc = src;
			mc.player = p;
			puppetOn = true;
		}

		final String[] puppetHotbar = new String[9];
		/** The watched player isn't in the recording at this moment (out of tracking range, respawning): their pose is held. */
		boolean outOfView;
		/** No saved world under the camera at this moment (its chunks weren't loaded any more when the clip was saved). */
		boolean noWorld;
		/** The viewer's own game mode while a POV frame uses the watched player's. */
		net.minecraft.world.level.GameType heldMode;
		/** The watched player's game mode: recorded for you, survival for anyone else (a server doesn't say). */
		net.minecraft.world.level.GameType watchedMode = net.minecraft.world.level.GameType.SURVIVAL;
		/** The watched player the puppet stood in for last (its hand is ticked while one is watched). */
		Entity puppetSrc;
		String hudFor;
		/** Whether the watched player's food and XP are unknown (anyone but the recording player): the HUD hides them. */
		boolean hideFoodXp;

		/** The recording player's hotbar, selected slot, food and XP at a tick; for anyone else they stay hidden. */
		private void hudState(LocalPlayer p, PovTimeline.Actor a, int tick) {
			float[] hud = a == null || !a.local ? null : PovTimeline.hud(a.item(tick, PovTimeline.HUD));
			hideFoodXp = hud == null;
			watchedMode = hud != null && hud.length > 5 && hud[5] >= 0 ? net.minecraft.world.level.GameType.byId((int) hud[5])
				: net.minecraft.world.level.GameType.SURVIVAL;
			var inv = p.getInventory();
			if (!watching.equals(hudFor)) {
				hudFor = watching; // another player: the puppet's hotbar is rebuilt
				java.util.Arrays.fill(puppetHotbar, null);
			}
			if (hud == null) {
				// Only the held item shows, in the one slot; nothing is invented for slots a server never sends.
				p.experienceLevel = 0;
				p.experienceProgress = 0;
				inv.setSelectedSlot(0);
				for (int i = 0; i < 9; i++) {
					if (puppetHotbar[i] == null) {
						puppetHotbar[i] = "";
						inv.setItem(i, net.minecraft.world.item.ItemStack.EMPTY);
					}
				}
				return;
			}
			inv.setSelectedSlot(Math.max(0, Math.min(8, (int) hud[4])));
			for (int i = 0; i < 9; i++) {
				String it = a.item(tick, PovTimeline.HOTBAR + i);
				if (!it.equals(puppetHotbar[i])) {
					puppetHotbar[i] = it;
					inv.setItem(i, Mc263Pov.decodeItem(registries, it));
				}
			}
			p.getFoodData().setFoodLevel((int) hud[0]);
			p.getFoodData().setSaturation(hud[1]);
			p.experienceLevel = (int) hud[2];
			p.experienceProgress = hud[3];
		}

		private double armourSum;

		/** The armour points of the recorded armour items (Minecraft adds them when an entity ticks; the copies never tick). */
		private double armour(LocalPlayer p) {
			armourSum = 0;
			for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD}) {
				p.getItemBySlot(slot).forEachModifier(slot, (attr, mod) -> {
					if (attr.equals(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR)
						&& mod.operation() == net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE) {
						armourSum += mod.amount();
					}
				});
			}
			return armourSum;
		}

		void puppetOut() {
			if (puppetOn) {
				puppetOn = false;
				Minecraft.getInstance().player = heldPlayer;
				heldPlayer = null;
				Minecraft mcOut = Minecraft.getInstance();
				if (heldMode != null && mcOut.gameMode != null) {
					((PovGameModeAccessor) mcOut.gameMode).flint$setMode(heldMode);
				}
				heldMode = null;
			}
		}

		double exportProgress() {
			return exportTotal == 0 ? 0 : exportIndex / (double) exportTotal;
		}

		/** Starts an offline export of the whole clip from the watched player's eyes (the clock jumps to its start). */
		String startExport(Path out, int width, int height, int fps) {
			if (sink != null) {
				return "already exporting";
			}
			ClipService service = Clips.service();
			if (service == null || PovExport.grabber == null) {
				exportStatus = "Export needs Recap's encoder, which isn't running.";
				return exportStatus;
			}
			try {
				sink = service.beginFrames(new FrameSink.Spec(width, height, fps, out, ClipSettings.Quality.HIGH,
					PovSound.exportBegin(out, fps, PovExport.frames(duration(), fps), world.clipStartEpochMs, timeline, watching)));
			} catch (RuntimeException e) {
				exportStatus = "Export couldn't start: " + e.getMessage();
				return exportStatus;
			}
			exportFps = fps;
			// Drawn offscreen at the export's size for its frames (the window's size comes back at the end).
			Clips.povExportBeat();
			PovCompat.exportTargetBegin(width, height);
			exportW = width;
			exportH = height;
			exportIndex = 0;
			exportTotal = PovExport.frames(duration(), fps);
			playing = false;
			Minecraft mc = Minecraft.getInstance();
			savedFpsLimit = mc.options.framerateLimit().get();
			savedVsync = mc.options.enableVsync().get();
			mc.options.framerateLimit().set(260);
			mc.options.enableVsync().set(false);
			exportStatus = "";
			return "exporting " + exportTotal + " frames to " + out;
		}

		/** After a frame's world: copy it, then step the clock one frame; the last frame finishes the file. */
		void exportFrame() {
			Clips.povExportBeat();
			try {
				if (!PovExport.grabber.grab(sink, exportW, exportH)) {
					throw new IllegalStateException("the frame copy failed");
				}
			} catch (Exception e) {
				FlintClient.LOGGER.warn("Flint: POV export failed", e);
				sink.cancel();
				endExport("Export failed: " + e.getMessage());
				return;
			}
			exportIndex++;
			// The next frame at the export's size again, even if the window was resized meanwhile.
			PovCompat.exportTargetEnsure(exportW, exportH);
			if (exportIndex >= exportTotal) {
				FrameSink done = sink;
				endExport("Finishing the video...");
				done.end().whenComplete((path, error) -> Minecraft.getInstance().execute(() -> exportStatus = error == null
					? "Exported: " + path.getFileName() : "Export failed: " + error.getMessage()));
			}
		}

		void cancelExport() {
			if (sink != null) {
				sink.cancel();
				endExport("Export cancelled.");
			}
		}

		private void endExport(String status) {
			sink = null;
			PovCompat.exportTargetEnd();
			exportStatus = status;
			Minecraft mc = Minecraft.getInstance();
			mc.options.framerateLimit().set(savedFpsLimit);
			mc.options.enableVsync().set(savedVsync);
			base = duration();
			baseNanos = System.nanoTime();
		}

		void fail(String message, Throwable cause) {
			FlintClient.LOGGER.warn("Flint: POV: {}", message, cause);
			error = message;
			if (swapped) {
				restore();
			}
		}

		void build(Minecraft mc, PovTimeline tl, PovWorld w) {
			if (!w.gameVersion.equals(PovCompat.version())) {
				fail("This clip was recorded in Minecraft " + w.gameVersion + "; its POV plays only there.", null);
				return;
			}
			if (!w.exact) {
				fail("The world changed too fast to record exactly during this clip, so its POV isn't shown.", null);
				return;
			}
			if (w.chunks.isEmpty()) {
				fail("This clip has no saved world.", null);
				return;
			}
			ClientPacketListener live = mc.getConnection();
			registries = live != null ? live.registryAccess() : Mc263Pov.lastRegistries;
			FeatureFlagSet features = live != null ? live.enabledFeatures() : Mc263Pov.lastFeatures != null ? Mc263Pov.lastFeatures
				: FeatureFlags.DEFAULT_FLAGS;
			if (registries == null) {
				fail("Join any world once, then open this POV (Minecraft needs its world data).", null);
				return;
			}
			timeline = tl;
			world = w;
			this.features = features;
			for (PovWorld.Event e : w.events) {
				if (e.kind == Mc263Pov.EVENT_SWAP) {
					swapAt = e.epochMs;
					swaps = java.util.Arrays.copyOf(swaps, swaps.length + 1);
					swapDims = java.util.Arrays.copyOf(swapDims, swapDims.length + 1);
					swaps[swaps.length - 1] = e.epochMs;
					swapDims[swapDims.length - 1] = new String(e.data, java.nio.charset.StandardCharsets.UTF_8);
				}
			}
			times = new ArrayList<>();
			for (PovWorld.Event e : w.events) {
				if (e.kind == Mc263Pov.EVENT_TIME) {
					times.add(e);
				} else if (e.kind == Mc263Pov.EVENT_LOOK && e.data.length == 8) {
					looks.add(e);
				}
			}
			PovSound.load(w);
			PovParticles.load(w, registries);
			Minecraft.getInstance().particleEngine.clearParticles();

			// The swap first (the level renderer must own the viewer's level before chunks and blocks arrive): the viewer's
			// level in, the live one (or none, on the title screen) kept aside.
			liveLevel = mc.level;
			liveCamera = mc.getCameraEntity();
			cameraType = mc.options.getCameraType();
			hudHidden = PovCompat.hudHidden(mc);
			segment = segmentAt(base);
			if (!makeLevel(mc, base)) {
				return;
			}

			mc.options.setCameraType(CameraType.FIRST_PERSON);
			PovCompat.setHudHidden(mc, true);
			applied = 0;
			applyTime(base);
			place(base);
			watch(watching);
			seek(base);
		}


		/** When the clip crossed a world change (0: none). */
		long swapAt;
		/** The world before it (dimension string), and which side of it is shown: 0 before, 1 after (or no change). */
		long[] swaps = new long[0];
		/** Each world change's world before it (dimension string). Segment i is the world before change i; the last, the clip's end. */
		String[] swapDims = new String[0];
		int segment = 1;
		int wantSegment = -1;
		double lastPlaced;
		FeatureFlagSet features;

		int segmentAt(double seconds) {
			long t = timeline.wallMs(seconds * 1000);
			PovTimeline.Actor held = timeline.actor(watching);
			if (swaps.length > 0 && held != null && !held.local) {
				int tk = timeline.tickAt(seconds * 1000);
				if (!held.presentAt(tk)) {
					int near = timeline.nearestPresent(held, tk);
					if (near >= 0) {
						t = timeline.wallMs(timeline.tickMs(near)); // someone left behind: held in the world they were last seen in
					}
				}
			}
			return segmentOf(t);
		}

		/** Which world a moment belongs to: the number of world changes at or before it. */
		int segmentOf(long epochMs) {
			int n = 0;
			while (n < swaps.length && swaps[n] <= epochMs) {
				n++;
			}
			return n;
		}

		/** A saved chunk belongs to the world shown (chunks of the world before a change were saved just before it). */
		boolean inSegment(PovWorld.Chunk c) {
			return swaps.length == 0 || segmentOf(c.capturedEpochMs) == segment;
		}

		/**
		 * The viewer's level for the world shown (before or after a world change inside the clip): its dimension, chunks rolled
		 * back to the clip's start, and everyone recorded as copies in it. Built again when playback crosses the change.
		 */
		boolean makeLevel(Minecraft mc, double seconds) {
			String[] dim = (segment < swapDims.length ? swapDims[segment] : world.dimension).split("\\|");
			ResourceKey<Level> dimKey = ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim[0]));
			Holder<DimensionType> type = registries.lookupOrThrow(Registries.DIMENSION_TYPE)
				.getOrThrow(ResourceKey.create(Registries.DIMENSION_TYPE, Identifier.parse(dim[1])));
			long seed = Long.parseLong(dim[2]);
			int sea = Integer.parseInt(dim[3]);
			entities.clear();
			poses.clear();
			bobs.clear();
			appliedTick.clear();
			appliedItems.clear();
			appliedMeta.clear();
			puppetOut();
			puppet = null;
			java.util.Arrays.fill(puppetHotbar, null); // the new puppet starts empty: its hotbar is set again
			infos.clear();

			Connection connection = new Connection(PacketFlow.CLIENTBOUND);
			listener = new ClientPacketListener(mc, connection, PovCompat.cookie(mc, registries, features));
			level = PovCompat.level(mc, listener, dimKey, type, seed, sea);
			((PovListenerAccessor) listener).flint$setLevel(level);
			level.setRainLevel(world.rain);
			level.setThunderLevel(world.thunder);
			PovCompat.setLevel(mc, level);
			if (mc.player == null || (ownPlayer != null && mc.player == ownPlayer)) {
				ownPlayer = PovCompat.player(mc, level, listener);
				ownPlayer.setId(999_999); // never added to a level, but drawn as the player (26.x asserts an id)
				ownPlayer.setPos(0, -4096, 0);
				mc.player = ownPlayer;
				mc.gameMode = new MultiPlayerGameMode(mc, listener);
				mc.gameMode.setLocalMode(GameType.SPECTATOR);
			}
			swapped = true;

			PovTimeline.Actor watchedActor = timeline.actor(watching);
			int cx = 0;
			int cz = 0;
			if (watchedActor != null) {
				PovTimeline.Pose start = new PovTimeline.Pose();
				timeline.sample(watchedActor, seconds * 1000, start);
				if (!start.present) {
					int near = timeline.nearestPresent(watchedActor, start.tick);
					if (near >= 0) {
						timeline.sample(watchedActor, timeline.tickMs(near), start);
					}
				}
				cx = (int) Math.floor(start.x) >> 4;
				cz = (int) Math.floor(start.z) >> 4;
			} else if (!world.chunks.isEmpty()) {
				cx = world.chunks.get(0).x;
				cz = world.chunks.get(0).z;
			}
			centreX = cx;
			centreZ = cz;
			level.getChunkSource().updateViewCenter(cx, cz);
			// The world as saved, then rolled back to the clip's first moment.
			for (PovWorld.Chunk c : world.chunks) {
				if (!inSegment(c)) {
					continue;
				}
				if (Math.max(Math.abs(c.x - cx), Math.abs(c.z - cz)) > CHUNKS_KEPT) {
					continue;
				}
				RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(c.data), registries);
				listener.handleLevelChunkWithLight(ClientboundLevelChunkWithLightPacket.STREAM_CODEC.decode(buf));
			}
			for (long[] undo : segment < swaps.length ? List.<long[]>of() : world.rollback()) {
				level.setServerVerifiedBlockState(BlockPos.of(undo[0]), Block.stateById((int) undo[1]), 19);
			}
			during = segment < swaps.length ? List.of() : world.during();
			applied = 0;
			timeApplied = -1;

			// Everyone recorded, as copies in the viewer's level.
			int id = 1_000_000;
			for (PovTimeline.Actor a : timeline.actors) {
				Entity e = create(a);
				if (e == null) {
					continue;
				}
				e.setId(id++);
				e.setPos(0, -4096, 0);
				level.addEntity(e);
				entities.put(a.key, e);
				poses.put(a.key, new PovTimeline.Pose());
			}
			if (!entities.containsKey(watching)) {
				fail("That player isn't in this clip's recording.", null);
				return false;
			}
			return true;
		}

		/** Playback crossed the clip's world change: the other world's level (on the tick, outside drawing). */
		void switchSegment(Minecraft mc) {
			segment = wantSegment;
			wantSegment = -1;
			FlintClient.LOGGER.info("Flint: POV crossed the clip's world change: now showing the world {}", segment < swaps.length ? "before" : "after");
			if (makeLevel(mc, lastPlaced)) {
				applyTime(lastPlaced);
				place(lastPlaced);
				watch(watching);
			}
		}

		private Entity create(PovTimeline.Actor a) {
			UUID uuid = new UUID(a.uuidMost, a.uuidLeast);
			if (a.player()) {
				String[] parts = a.name.split("\0", -1);
				GameProfile profile = PovCompat.profile(uuid, parts[0], parts.length >= 3 && !parts[1].isEmpty() ? parts[1] : null,
					parts.length >= 3 && !parts[2].isEmpty() ? parts[2] : null);
				PlayerInfo info = new PlayerInfo(profile, false);
				infos.put(uuid, info);
				((PovListenerAccessor) listener).flint$playerInfos().put(uuid, info);
				return new RemotePlayer(level, profile);
			}
			EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.parse(a.type)).orElse(null);
			if (type == null) {
				return null;
			}
			Entity e = PovCompat.create(type, level);
			if (e != null) {
				e.setUUID(uuid);
			}
			return e;
		}

		/** The time-of-day update in force at a clip time. */
		private void applyTime(double seconds) {
			PovWorld.Event last = null;
			long at = timeline.wallMs(seconds * 1000);
			for (PovWorld.Event e : times) {
				if (e.epochMs <= at || last == null) {
					last = e;
				}
			}
			if (last != null) {
				RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(last.data), registries);
				listener.handleSetTime(ClientboundSetTimePacket.STREAM_CODEC.decode(buf));
			}
		}

		private double timeApplied = -1;

		/** Blocks and everyone at a clip time. */
		/** The chunk cache's centre (chunk coordinates). */
		int centreX;
		int centreZ;

		/**
		 * The camera moved far from the chunk cache's centre (a teleport, a respawn elsewhere inside the clip): centre it there and
		 * feed the saved chunks around it again, rolled back to the clip's start; the block log is replayed up to now by place().
		 */
		private void recentre(int cx, int cz) {
			centreX = cx;
			centreZ = cz;
			level.getChunkSource().updateViewCenter(cx, cz);
			for (PovWorld.Chunk c : world.chunks) {
				if (!inSegment(c)) {
					continue;
				}
				if (Math.max(Math.abs(c.x - cx), Math.abs(c.z - cz)) > CHUNKS_KEPT) {
					continue;
				}
				RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(c.data), registries);
				listener.handleLevelChunkWithLight(ClientboundLevelChunkWithLightPacket.STREAM_CODEC.decode(buf));
			}
			for (long[] undo : segment < swaps.length ? List.<long[]>of() : world.rollback()) {
				level.setServerVerifiedBlockState(BlockPos.of(undo[0]), Block.stateById((int) undo[1]), 19);
			}
			applied = 0;
		}

		void place(double seconds) {
			long at = timeline.wallMs(seconds * 1000);
			lastPlaced = seconds;
			if (swaps.length > 0) {
				int want = segmentAt(seconds);
				if (want != segment) {
					wantSegment = want;
				}
			}
			Entity cam = entities.get(watching);
			noWorld = cam != null && cam.getY() > -2000
				&& level.getChunkSource().getChunk((int) Math.floor(cam.getX()) >> 4, (int) Math.floor(cam.getZ()) >> 4, false) == null;
			if (cam != null && cam.getY() > -2000) {
				int ccx = (int) Math.floor(cam.getX()) >> 4;
				int ccz = (int) Math.floor(cam.getZ()) >> 4;
				if (Math.max(Math.abs(ccx - centreX), Math.abs(ccz - centreZ)) > 8) {
					recentre(ccx, ccz);
				}
			}
			// The clip's sounds as its time passes them (PovSound).
			PovSound.play(at, playing && sink == null);
			// The clip's particles too (also while exporting: the export's frames step the time).
			PovParticles.play(at, level);
			// Block changes: forward to the time, or back on a seek.
			while (applied < during.size() && during.get(applied).epochMs <= at) {
				PovWorld.Change c = during.get(applied++);
				level.setServerVerifiedBlockState(BlockPos.of(c.pos), Block.stateById(c.after), 19);
			}
			while (applied > 0 && during.get(applied - 1).epochMs > at) {
				PovWorld.Change c = during.get(--applied);
				level.setServerVerifiedBlockState(BlockPos.of(c.pos), Block.stateById(c.before), 19);
			}
			if (Math.abs(seconds - timeApplied) > 1.5) {
				applyTime(seconds);
			}
			double ms = seconds * 1000;
			for (PovTimeline.Actor a : timeline.actors) {
				Entity e = entities.get(a.key);
				if (e == null) {
					continue;
				}
				PovTimeline.Pose p = poses.get(a.key);
				Integer lastTick = appliedTick.get(a.key);
				// Another player's POV plays as far ahead as the recording client saw them late (PovTimeline.Actor.leadMs): their
				// view as it was on their own screen, not 3 ticks of easing and the network behind it.
				timeline.sample(a, a.key.equals(watching) && !a.local && serverCamera
					? ms + (a.leadMs > 0 ? a.leadMs : PovTimeline.DEFAULT_LEAD_MS) : ms, p);
				if (a.key.equals(watching) && a.local && p.present) {
					look(ms, p); // your own camera exactly as it was on screen, frame by frame
				}
				if (a.key.equals(watching)) {
					outOfView = !p.present;
					if (!p.present) {
						int near = timeline.nearestPresent(a, p.tick);
						if (near >= 0) {
							timeline.sample(a, timeline.tickMs(near), p); // held where last (or next) recorded
						}
					}
				}
				if (!p.present) {
					e.setPos(e.getX(), -4096, e.getZ());
					e.setOldPosAndRot();
					continue;
				}
				if (lastTick == null || lastTick != p.tick) {
					walkRestore(e, a.key);
					tickChanged(a, e, lastTick == null ? -1 : lastTick, p.tick);
					walkSave(e, a.key);
					appliedTick.put(a.key, p.tick);
				}
				e.setPos(p.x, p.y, p.z);
				e.setYRot(p.yaw);
				e.setXRot(p.pitch);
				e.setYHeadRot(p.headYaw);
				e.setOldPosAndRot();
				e.setInvisible(p.has(PovTimeline.INVISIBLE));
				e.setPose(p.has(PovTimeline.FALL_FLYING) ? Pose.FALL_FLYING : p.has(PovTimeline.SWIMMING) ? Pose.SWIMMING
					: p.has(PovTimeline.CROUCHING) ? Pose.CROUCHING : Pose.STANDING);
				e.setShiftKeyDown(p.has(PovTimeline.CROUCHING));
				e.setSprinting(p.has(PovTimeline.SPRINTING));
				e.setOnGround(p.has(PovTimeline.ON_GROUND));
				if (e instanceof LivingEntity living) {
					living.setYBodyRot(p.bodyYaw);
					living.yBodyRotO = p.bodyYaw;
					living.yHeadRotO = p.headYaw;
					living.hurtTime = p.hurt;
					living.hurtDuration = 10;
					PovCompat.setSwing(living, p.attack, (p.flags & 128) != 0);
					walkShow(living, a.key, timeline.fraction(p.tick, ms));
					if (a.key.equals(watching)) {
						// The view bobs with each step and the hand lags a turn, as when playing (a copy isn't ticked: both stood still).
						com.flintclient.client.clips.pov.PovBob bob = bobs.computeIfAbsent(a.key, k -> new com.flintclient.client.clips.pov.PovBob());
						bob.advance(a, Math.min(p.tick + 1, timeline.ticks() - 1));
						hand.advance(a, Math.min(p.tick + 1, timeline.ticks() - 1), this::cooldownTicks, this::sameItemType); // the post-1.9 dip after each click
						bobF = timeline.fraction(p.tick, ms);
						PovCompat.setBob(e, bob.walk(bobF), bob.bob(bobF));
					}
				}
			}
			timeApplied = seconds;
		}

		/** Each copy's true walk cycle (speedOld, speed, position) as stepped once per recorded tick. */
		private final Map<String, float[]> walkTruth = new HashMap<>();

		private void walkRestore(Entity e, String key) {
			float[] t = walkTruth.get(key);
			if (t != null && e instanceof LivingEntity living) {
				com.flintclient.client.mixin.pov.PovWalkAccessor w = (com.flintclient.client.mixin.pov.PovWalkAccessor) living.walkAnimation;
				w.flint$setSpeedOld(t[0]);
				w.flint$setSpeed(t[1]);
				w.flint$setPosition(t[2]);
			}
		}

		private void walkSave(Entity e, String key) {
			if (e instanceof LivingEntity living) {
				com.flintclient.client.mixin.pov.PovWalkAccessor w = (com.flintclient.client.mixin.pov.PovWalkAccessor) living.walkAnimation;
				walkTruth.put(key, new float[] {w.flint$speedOld(), w.flint$speed(), w.flint$position()});
			}
		}

		/**
		 * The walk cycle at the replay's own moment inside its tick ({@code f}): Minecraft draws it with the live game's partial
		 * tick, which doesn't line up with the replay (the legs shook); the fields are set so that its draw lands on the replay's.
		 */
		private void walkShow(LivingEntity living, String key, float f) {
			float[] t = walkTruth.get(key);
			if (t == null) {
				return;
			}
			float live = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true);
			float speed = t[0] + (t[1] - t[0]) * f;
			float target = t[2] - t[1] * (1F - f);
			com.flintclient.client.mixin.pov.PovWalkAccessor w = (com.flintclient.client.mixin.pov.PovWalkAccessor) living.walkAnimation;
			w.flint$setSpeedOld(speed);
			w.flint$setSpeed(speed);
			w.flint$setPosition(target + speed * (1F - live));
		}

		/** A new recorded tick for an actor: equipment, metadata and the walk cycle step (as Minecraft does once a tick). */
		private void tickChanged(PovTimeline.Actor a, Entity e, int from, int to) {
			String meta = a.metaAt(to);
			if (!meta.equals(appliedMeta.get(a.key))) {
				appliedMeta.put(a.key, meta);
				var values = Mc263Pov.decodeMeta(registries, meta);
				if (!values.isEmpty()) {
					e.getEntityData().assignValues(values);
				}
			}
			if (e instanceof LivingEntity living) {
				String[] items = appliedItems.computeIfAbsent(a.key, k -> new String[6]);
				for (int s = 0; s < 6; s++) {
					String item = a.item(to, s);
					if (!item.equals(items[s])) {
						items[s] = item;
						living.setItemSlot(SLOTS[s], Mc263Pov.decodeItem(registries, item));
					}
				}
				// The walk cycle: one step per recorded tick going forward; a jump restarts it from the last few ticks.
				int start = to > from && to - from <= 4 ? from + 1 : Math.max(1, to - 8);
				if (!(to > from && to - from <= 4)) {
					PovCompat.walkReset(living);
				}
				for (int t = Math.max(1, start); t <= to; t++) {
					double dx = a.x(t) - a.x(t - 1);
					double dz = a.z(t) - a.z(t - 1);
					float distance = (float) Math.sqrt(dx * dx + dz * dz);
					PovCompat.walkStep(living, Math.min(distance * 4F, 1F));
				}
			}
		}

		/** Watching over a live world whose player or connection has gone (kicked, disconnected). */
		boolean liveGone(Minecraft mc) {
			return swapped && liveLevel != null && (mc.player == null || mc.getConnection() == null || mc.player.level() != liveLevel);
		}

		/** Every live chunk around the player reported ready to render again (ClientLevel.onChunkLoaded). */
		private static void readyAgain(Minecraft mc, ClientLevel live) {
			if (mc.player == null) {
				return;
			}
			int r = mc.options.getEffectiveRenderDistance() + 2;
			int cx = (int) Math.floor(mc.player.getX()) >> 4;
			int cz = (int) Math.floor(mc.player.getZ()) >> 4;
			int n = 0;
			for (int x = cx - r; x <= cx + r; x++) {
				for (int z = cz - r; z <= cz + r; z++) {
					var chunk = live.getChunkSource().getChunk(x, z, false);
					if (chunk != null) {
						PovCompat.readyAgain(mc, live, x, z, chunk);
						n++;
					}
				}
			}
			FlintClient.LOGGER.info("Flint: POV restore: {} live chunks ready again", n);
		}

		/** Puts the game back as it was before the viewer. */
		void restore() {
			Minecraft mc = Minecraft.getInstance();
			puppetOut();
			if (!swapped) {
				return;
			}
			swapped = false;
			if (ownPlayer != null) {
				mc.player = null;
				mc.gameMode = null;
				ownPlayer = null;
			}
			// The live world comes back whenever its player and connection are still there, whatever mc.level is now (something
			// may have swapped it meanwhile): only a world that is really gone (kick, disconnect, a new dimension) is left alone.
			boolean liveOk = liveLevel != null && mc.player != null && mc.getConnection() != null && mc.player.level() == liveLevel;
			FlintClient.LOGGER.info("Flint: POV restore: liveOk={} mc.level={} viewer={} live={}", liveOk, mc.level == level ? "viewer"
				: mc.level == liveLevel ? "live" : mc.level == null ? "null" : "other", level != null, liveLevel != null);
			if (liveOk) {
				if (mc.level != liveLevel) {
					PovCompat.setLevel(mc, liveLevel);
				}
				mc.setCameraEntity(liveCamera != null && !liveCamera.isRemoved() ? liveCamera : mc.player);
				PovCompat.allChanged(mc); // every live section rebuilt at once
				// Minecraft only draws a chunk once it has been told the chunk is ready (when it arrives from the server); the
				// live chunks arrived long before, and resetting the renderer for the POV level forgot them: told again here.
				readyAgain(mc, liveLevel);
			} else if (mc.level == level) {
				// No live world to go back to (the title screen, or its connection went while watching): no world.
				PovCompat.setLevel(mc, null);
			}
			mc.options.setCameraType(cameraType);
			PovCompat.setHudHidden(mc, hudHidden);
		}

		void close(boolean giveTime) {
			cancelExport();
			PovSound.close();
			PovParticles.close();
			double t = time();
			restore();
			session = null;
			Minecraft mc = Minecraft.getInstance();
			if (PovCompat.screen(mc) == screen) {
				PovCompat.setScreen(mc, returnTo);
			}
			if (giveTime && onBack != null) {
				onBack.accept(t);
			}
		}
	}
}

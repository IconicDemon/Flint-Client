package com.flintclient.client.clips.pov.platform;

import com.flintclient.client.FlintClient;
import com.flintclient.client.clips.pov.PovBlockLog;
import com.flintclient.client.clips.pov.PovRing;
import com.flintclient.client.clips.pov.PovTimeline;
import com.flintclient.client.clips.pov.PovViewer;
import com.flintclient.client.clips.pov.PovWorld;
import com.flintclient.client.control.feature.clips.ClipService;
import com.flintclient.client.control.feature.clips.Clips;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Minecraft 26.3's POV recorder. Each client tick it samples who is around you into {@link PovRing} (positions, angles,
 * swing, hurt, pose, equipment on change, metadata keyframes once a second); every block change and chunk load of the live
 * world goes into {@link PovBlockLog}; the server's time updates are kept. When a clip is saved (the clip engine's sidecar
 * hook, on its save worker), the chunks around the fight are copied on the game thread a few per tick (as Minecraft's own
 * chunk-with-light packet, the exact data the client would receive) and both sidecars are written off the game thread.
 *
 * <p>Cost while playing: a tick samples at most {@link PovRing#MAX_ACTORS} entities into preallocated arrays; items and
 * metadata are encoded only when they change (metadata at most once a second per entity); a block change is five array
 * writes. Nothing runs per frame unless the viewer is open.
 */
public final class Mc263Pov {
	/** 2 minutes (the longest clip) and a margin, at 20 ticks per second. */
	private static final int RING_TICKS = 20 * 130;
	private static final double RADIUS = 32;
	/** Chunks saved around you (and around everyone recorded): a radius in chunks. */
	private static final int CHUNK_RADIUS = 6;
	/** Game-thread time spent copying chunks per tick while a save is pending. */
	private static final long CAPTURE_BUDGET_NS = 2_000_000L;
	/** The biome zoom seed a 26.4 world names (worldDim): none. */
	private static final long NO_ZOOM_SEED = 0L;
	static final int EVENT_TIME = 1;
	/** Your view's yaw and pitch on one rendered frame (two floats): the own POV's camera exactly as it was on screen. */
	static final int EVENT_LOOK = 9;
	/**
	 * A world change inside the recording (a respawn into another world, a server sending you to its lobby or arena): its
	 * time, with the world before it (its dimension string) as data. The timeline, sounds and block log carry on across it.
	 */
	static final int EVENT_SWAP = 10;
	/** The world just left, while its loaded chunks are being copied (a few per tick), and when it was left. */
	private static ClientLevel previous;
	/** One world left while recording: when, its dimension string, and its chunks as copied. The last few are kept. */
	private static final class Prev {
		long at;
		String dim;
		final List<ClientboundLevelChunkWithLightPacket> chunks = new ArrayList<>();
		final List<int[]> pos = new ArrayList<>();
	}

	private static final ArrayDeque<Prev> PREVS = new ArrayDeque<>();
	private static final ArrayDeque<long[]> PREV_TODO = new ArrayDeque<>();
	private static double lastX;
	private static double lastZ;

	static String dimOf(ClientLevel lv) {
		return lv.dimension().identifier() + "|" + lv.dimensionTypeRegistration().unwrapKey().map(k -> k.identifier().toString()).orElse("");
	}

	/**
	 * The world as the clip names it: dimension | biome zoom seed | sea level. 26.4 sends no seed (its biomes are stored per
	 * block, the zoom applied when the world is made), so the seed is 0: the viewer's level has no zoom to seed.
	 */
	static String worldDim(ClientLevel lv) {
		return dimOf(lv) + "|" + NO_ZOOM_SEED + "|" + lv.getSeaLevel();
	}

	/** The game swapped worlds while recording: keep everything recorded, and copy the world left behind around where you were. */
	private static void swapped(ClientLevel old) {
		Prev prev = new Prev();
		prev.at = System.currentTimeMillis();
		prev.dim = worldDim(old);
		PREVS.addLast(prev);
		while (PREVS.size() > 4 || PREVS.peekFirst().at < prev.at - RING_TICKS * 50L) {
			PREVS.removeFirst(); // older than any clip can reach
		}
		previous = old;
		PREV_TODO.clear();
		int pcx = (int) Math.floor(lastX) >> 4;
		int pcz = (int) Math.floor(lastZ) >> 4;
		List<long[]> all = new ArrayList<>();
		for (int dx = -CHUNK_RADIUS; dx <= CHUNK_RADIUS; dx++) {
			for (int dz = -CHUNK_RADIUS; dz <= CHUNK_RADIUS; dz++) {
				all.add(new long[] {pcx + dx, pcz + dz, (long) dx * dx + (long) dz * dz});
			}
		}
		all.sort((a, b) -> Long.compare(a[2], b[2]));
		PREV_TODO.addAll(all);
		FlintClient.LOGGER.info("Flint: POV world change while recording (from {}): timeline kept, copying the world before it", prev.dim);
	}

	private static void copyPrevious() {
		long until = System.nanoTime() + CAPTURE_BUDGET_NS;
		while (!PREV_TODO.isEmpty() && System.nanoTime() < until) {
			long[] c = PREV_TODO.poll();
			int x = (int) c[0];
			int z = (int) c[1];
			LevelChunk chunk = previous.getChunkSource().getChunk(x, z, false);
			if (chunk != null) {
				PREVS.peekLast().chunks.add(new ClientboundLevelChunkWithLightPacket(chunk, previous.getLightEngine(), null, null));
				PREVS.peekLast().pos.add(new int[] {x, z});
			}
		}
		if (PREV_TODO.isEmpty()) {
			FlintClient.LOGGER.info("Flint: POV world change: {} chunks of the world before kept", PREVS.peekLast().chunks.size());
			previous = null;
		}
	}
	private static final int LOOKS = 1 << 15;
	private static final long[] LOOK_AT = new long[LOOKS];
	private static final float[] LOOK_YAW = new float[LOOKS];
	private static final float[] LOOK_PITCH = new float[LOOKS];
	private static int lookNext;
	private static int lookCount;

	/** Each rendered frame while playing (not while a POV is shown): your camera's yaw and pitch, as drawn. */
	public static void lookFrame() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.level != recording) {
			return;
		}
		float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
		LOOK_AT[lookNext] = System.currentTimeMillis();
		LOOK_YAW[lookNext] = mc.player.getViewYRot(pt);
		LOOK_PITCH[lookNext] = mc.player.getViewXRot(pt);
		lookNext = (lookNext + 1) % LOOKS;
		lookCount = Math.min(LOOKS, lookCount + 1);
	}
	private static final String[] NO_ITEMS = new String[PovTimeline.SLOTS];
	private static final EquipmentSlot[] SLOTS = {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND, EquipmentSlot.FEET, EquipmentSlot.LEGS,
		EquipmentSlot.CHEST, EquipmentSlot.HEAD};

	private static final double[] CAM = new double[5];
	private static final PovRing RING = new PovRing(RING_TICKS);
	private static final PovBlockLog LOG = new PovBlockLog(1 << 16, 4096);
	private static final ArrayDeque<long[]> TIME_AT = new ArrayDeque<>();
	private static final ArrayDeque<ClientboundSetTimePacket> TIME_PACKETS = new ArrayDeque<>();
	private static final Map<Entity, Track> TRACKS = new IdentityHashMap<>();
	private static final Entity[] NEAR = new Entity[PovRing.MAX_ACTORS];
	private static final double[] NEAR_D = new double[PovRing.MAX_ACTORS];
	private static ClientLevel recording;
	private static long tickNo;
	private static boolean installed;
	private static Capture pending;
	/** The last live world's registries and settings, so a clip can be watched after leaving it. */
	static RegistryAccess.Frozen lastRegistries;
	static net.minecraft.world.flag.FeatureFlagSet lastFeatures;

	private Mc263Pov() {
	}

	/** Per tracked entity: its ring id and what was last encoded for it (so unchanged items aren't re-encoded). */
	private static final class Track {
		int id;
		final ItemStack[] stacks = new ItemStack[6];
		final String[] items = new String[PovTimeline.SLOTS];
		/** The recording player's hotbar as last encoded, and its HUD state. */
		final ItemStack[] hotbar = new ItemStack[9];
		final int[] hotbarCount = new int[9];
		int food = -1;
		float saturation = -1;
		int level = -1;
		float progress = -1;
		int selected = -1;
		int mode = -1;
		long seenTick;
		/** The server changed its metadata since the last keyframe. */
		boolean metaDirty;
		/** The server's last target for another player (x, y, z, yaw, pitch). */
		final double[] cam = new double[5];
		boolean camSeen;
	}

	// ------------------------------------------------------------------ recording

	public static void tick() {
		Minecraft mc = Minecraft.getInstance();
		if (!installed) {
			install();
		}
		if (Mc263PovViewer.active()) {
			Mc263PovViewer.tick();
			return;
		}
		ClientLevel level = mc.level;
		if (level != recording) {
			if (recording != null && level != null && mc.player != null) {
				// A world change on the same server (a respawn elsewhere, a lobby or arena teleport): the clip carries on across it.
				swapped(recording);
			} else {
				RING.clear();
				LOG.clear();
				TRACKS.clear();
				TIME_AT.clear();
				TIME_PACKETS.clear();
				PovSound.clear();
				PovParticles.clear();
				previous = null;
				PREVS.clear();
				PREV_TODO.clear();
			}
			recording = level;
			if (pending != null) {
				pending.fail("the world changed while saving");
			}
		}
		if (previous != null) {
			try {
				copyPrevious();
			} catch (RuntimeException e) {
				FlintClient.LOGGER.warn("Flint: POV copy of the world before a world change failed", e);
				previous = null;
			}
		}
		if (level == null || mc.player == null) {
			return;
		}
		ClientPacketListener connection = mc.getConnection();
		if (connection != null) {
			lastRegistries = connection.registryAccess();
			lastFeatures = connection.enabledFeatures();
		}
		try {
			sample(mc, level);
			if (pending != null) {
				pending.step(level);
			}
		} catch (RuntimeException e) {
			FlintClient.LOGGER.warn("Flint: POV recording failed this tick", e);
		}
	}

	private static void install() {
		installed = true;
		PovViewer.install(Mc263PovViewer::open);
		registerSidecar();
		installGrabber();
	}

	/**
	 * POV export copies frames with Recap's own frame grab (RecapHooks.grabInto on this line, from the clip engine), looked up
	 * by name so POV builds and runs without the engine; no engine, no export (the button stays hidden).
	 */
	private static void installGrabber() {
		try {
			java.lang.invoke.MethodHandle grab = java.lang.invoke.MethodHandles.publicLookup().findStatic(
				Class.forName("com.flintclient.client.clips.RecapHooks"), "grabInto", java.lang.invoke.MethodType.methodType(boolean.class,
					com.flintclient.client.control.feature.clips.FrameSink.class, int.class, int.class));
			com.flintclient.client.clips.pov.PovExport.grabber = (sink, w, h) -> {
				try {
					return (boolean) grab.invokeExact(sink, w, h);
				} catch (Throwable t) {
					FlintClient.LOGGER.warn("Flint: POV export frame copy failed", t);
					return false;
				}
			};
		} catch (ReflectiveOperationException | LinkageError e) {
			// No clip engine on this build: POV plays, Export stays hidden.
		}
	}

	private static boolean sidecarRegistered;

	/** Registers the sidecar writer once the clip engine is up (the engine installs itself at start-up on its line). */
	private static void registerSidecar() {
		ClipService service = Clips.service();
		if (service != null && !sidecarRegistered) {
			sidecarRegistered = true;
			service.addSidecarWriter(Mc263Pov::writeSidecars);
		}
	}

	private static void sample(Minecraft mc, ClientLevel level) {
		if (!sidecarRegistered && (tickNo & 63) == 0) {
			registerSidecar();
		}
		tickNo++;
		long now = System.currentTimeMillis();
		RING.beginTick(now);
		Entity self = mc.player;
		lastX = self.getX();
		lastZ = self.getZ();
		record(level, self, true);
		// The nearest others within RADIUS, players and living entities before the rest, without allocating.
		int n = 0;
		for (Entity e : level.entitiesForRendering()) {
			if (e == self || e.isRemoved()) {
				continue;
			}
			double d = e.distanceToSqr(self);
			if (d > RADIUS * RADIUS) {
				continue;
			}
			if (!(e instanceof LivingEntity)) {
				d += 1e6; // after every living one
			}
			if (n < NEAR.length - 1) {
				NEAR[n] = e;
				NEAR_D[n++] = d;
			} else {
				int worst = 0;
				for (int i = 1; i < n; i++) {
					if (NEAR_D[i] > NEAR_D[worst]) {
						worst = i;
					}
				}
				if (d < NEAR_D[worst]) {
					NEAR[worst] = e;
					NEAR_D[worst] = d;
				}
			}
		}
		for (int i = 0; i < n; i++) {
			record(level, NEAR[i], false);
			NEAR[i] = null;
		}
		if ((tickNo & 1023) == 0) {
			TRACKS.keySet().removeIf(e -> e.isRemoved() || tickNo - TRACKS.get(e).seenTick > 3000);
		}
	}

	private static void record(ClientLevel level, Entity e, boolean local) {
		Track track = TRACKS.get(e);
		if (track == null) {
			track = new Track();
			TRACKS.put(e, track);
			String type = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString();
			String key = e instanceof AbstractClientPlayer ? "p:" + e.getUUID() : "e:" + e.getId() + ":" + e.getUUID();
			track.id = RING.id(key, name(e), type, e.getUUID().getMostSignificantBits(), e.getUUID().getLeastSignificantBits(), local);
		}
		boolean first = track.seenTick == 0;
		track.seenTick = tickNo;
		float attack = 0;
		int hurt = 0;
		int flags = 0;
		float bodyYaw = e.getYRot();
		String[] items = NO_ITEMS;
		if (e instanceof LivingEntity living) {
			flags |= PovTimeline.LIVING;
			attack = PovCompat.swing(living);
			if (attack > 0 && PovCompat.swingOffhand(living)) {
				flags |= 128;
			}
			hurt = living.hurtTime;
			bodyYaw = living.yBodyRot;
			if (living.isFallFlying()) {
				flags |= PovTimeline.FALL_FLYING;
			}
			items = track.items;
			for (int i = 0; i < 6; i++) {
				ItemStack stack = living.getItemBySlot(SLOTS[i]);
				if (stack != track.stacks[i]) {
					track.stacks[i] = stack;
					String encoded = encodeItem(level.registryAccess(), stack);
					if (!encoded.equals(track.items[i])) {
						track.items[i] = encoded;
					}
				}
			}
		}
		if (local && e instanceof net.minecraft.world.entity.player.Player pl) {
			// The recording player's own HUD: hotbar (encoded on change) and food / saturation / XP / selected slot.
			var inv = pl.getInventory();
			for (int i = 0; i < 9; i++) {
				ItemStack st = inv.getItem(i);
				if (st != track.hotbar[i] || st.getCount() != track.hotbarCount[i]) {
					track.hotbar[i] = st;
					track.hotbarCount[i] = st.getCount();
					track.items[PovTimeline.HOTBAR + i] = encodeItem(level.registryAccess(), st);
				}
			}
			var fd = pl.getFoodData();
			int sel = inv.getSelectedSlot();
			if (fd.getFoodLevel() != track.food || fd.getSaturationLevel() != track.saturation || pl.experienceLevel != track.level
				|| pl.experienceProgress != track.progress || sel != track.selected || gameMode() != track.mode) {
				track.mode = gameMode();
				track.food = fd.getFoodLevel();
				track.saturation = fd.getSaturationLevel();
				track.level = pl.experienceLevel;
				track.progress = pl.experienceProgress;
				track.selected = sel;
				track.items[PovTimeline.HUD] = PovTimeline.hud(track.food, track.saturation, track.level, track.progress, sel, track.mode);
			}
			items = track.items;
		}
		if (e.isCrouching() || e.getPose() == Pose.CROUCHING) {
			flags |= PovTimeline.CROUCHING;
		}
		if (e.isSprinting()) {
			flags |= PovTimeline.SPRINTING;
		}
		if (e.isSwimming()) {
			flags |= PovTimeline.SWIMMING;
		}
		if (e.onGround()) {
			flags |= PovTimeline.ON_GROUND;
		}
		if (e.isInvisible()) {
			flags |= PovTimeline.INVISIBLE;
		}
		// Metadata: a keyframe once a second per entity (staggered by id), and on the first tick it is seen.
		String meta = null;
		if (first || track.metaDirty || (tickNo + e.getId()) % 20 == 0) {
			track.metaDirty = false;
			meta = encodeMeta(level.registryAccess(), e);
		}
		RING.add(track.id, e.getX(), e.getY(), e.getZ(), e.getYRot(), e.getXRot(), e.getYHeadRot(), bodyYaw, e.getEyeHeight(), attack, hurt,
			flags, items, meta);
		if (!local && e instanceof AbstractClientPlayer && PovCompat.cameraTarget(e, CAM)) {
			// Another player's view as the server sent it: POV's camera for them runs through these (PovTimeline.camera).
			boolean fresh = !track.camSeen;
			for (int i = 0; i < 5; i++) {
				fresh |= CAM[i] != track.cam[i];
			}
			System.arraycopy(CAM, 0, track.cam, 0, 5);
			track.camSeen = true;
			RING.camera(track.id, CAM[0], CAM[1], CAM[2], (float) CAM[3], (float) CAM[4], fresh);
		}
	}

	/** The recording player's game mode id (-1 when unknown). */
	private static int gameMode() {
		var gm = Minecraft.getInstance().gameMode;
		return gm == null ? -1 : gm.getPlayerMode().getId();
	}

	/** The display name, with a player's skin (textures property and signature) after NULs, for the viewer's player list. */
	private static String name(Entity e) {
		String name = e.getName().getString();
		if (e instanceof AbstractClientPlayer p) {
			String[] skin = PovCompat.textures(p.getGameProfile());
			if (skin != null) {
				return name + '\0' + skin[0] + '\0' + (skin[1] == null ? "" : skin[1]);
			}
		}
		return name;
	}

	static String encodeItem(RegistryAccess registries, ItemStack stack) {
		if (stack.isEmpty()) {
			return "";
		}
		RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries);
		try {
			ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, stack);
			return Base64.getEncoder().encodeToString(bytes(buf));
		} catch (RuntimeException ex) {
			return "";
		} finally {
			buf.release();
		}
	}

	static ItemStack decodeItem(RegistryAccess registries, String encoded) {
		if (encoded == null || encoded.isEmpty()) {
			return ItemStack.EMPTY;
		}
		RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(Base64.getDecoder().decode(encoded)), registries);
		try {
			return ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
		} catch (RuntimeException ex) {
			return ItemStack.EMPTY;
		}
	}

	private static String encodeMeta(RegistryAccess registries, Entity e) {
		List<SynchedEntityData.DataValue<?>> values = e.getEntityData().getNonDefaultValues();
		if (values == null) {
			values = List.of();
		}
		RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries);
		try {
			ClientboundSetEntityDataPacket.STREAM_CODEC.encode(buf, new ClientboundSetEntityDataPacket(e.getId(), values));
			return Base64.getEncoder().encodeToString(bytes(buf));
		} catch (RuntimeException ex) {
			return null;
		} finally {
			buf.release();
		}
	}

	static List<SynchedEntityData.DataValue<?>> decodeMeta(RegistryAccess registries, String encoded) {
		if (encoded == null || encoded.isEmpty()) {
			return List.of();
		}
		RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(Base64.getDecoder().decode(encoded)), registries);
		try {
			return ClientboundSetEntityDataPacket.STREAM_CODEC.decode(buf).packedItems();
		} catch (RuntimeException ex) {
			return List.of();
		}
	}

	private static byte[] bytes(ByteBuf buf) {
		byte[] out = new byte[buf.readableBytes()];
		buf.getBytes(buf.readerIndex(), out);
		return out;
	}

	public static void blockChanged(Level level, BlockPos pos, BlockState before, BlockState after) {
		if (level != recording || before == after) {
			return;
		}
		LOG.change(pos.asLong(), PovWorld.chunkKey(pos.getX() >> 4, pos.getZ() >> 4), Block.getId(before), Block.getId(after),
			System.currentTimeMillis());
	}

	public static void chunkLoaded(ClientLevel level, int x, int z) {
		if (level == recording) {
			LOG.chunkLoaded(PovWorld.chunkKey(x, z), System.currentTimeMillis());
		}
	}

	public static void metaChanged(ClientPacketListener listener, int entityId) {
		if (recording == null || listener.getLevel() != recording) {
			return;
		}
		Entity e = recording.getEntity(entityId);
		Track track = e == null ? null : TRACKS.get(e);
		if (track != null) {
			track.metaDirty = true;
		}
	}

	/**
	 * The time update as a full clock sync: 26.x servers send the world clocks (day time) only at join and when a clock is
	 * changed ({@code /time set}); the once-a-second sync carries the game time alone. Replayed as received, the viewer's fresh
	 * clock manager never learnt the day time (night in the POV while the live world was at noon), so each recorded update
	 * carries every clock's state as this client has it right after the packet.
	 */
	private static ClientboundSetTimePacket fullTime(ClientPacketListener listener, ClientboundSetTimePacket packet) {
		try {
			java.util.Map<net.minecraft.core.Holder<net.minecraft.world.clock.WorldClock>, net.minecraft.world.clock.ClockNetworkState> all =
				new java.util.HashMap<>();
			net.minecraft.client.ClientClockManager clocks = listener.clockManager();
			listener.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.WORLD_CLOCK).listElements().forEach(h -> {
				net.minecraft.client.ClientClockManager.ClientClockInstance c = clocks.getInstance(h);
				all.put(h, new net.minecraft.world.clock.ClockNetworkState(c.totalTicks(), c.partialTick(), c.rate()));
			});
			return new ClientboundSetTimePacket(packet.gameTime(), all);
		} catch (RuntimeException e) {
			return packet;
		}
	}

	public static void timePacket(ClientPacketListener listener, ClientboundSetTimePacket packet) {
		if (listener.getLevel() != recording || recording == null) {
			return;
		}
		TIME_PACKETS.addLast(fullTime(listener, packet));
		TIME_AT.addLast(new long[] {System.currentTimeMillis()});
		while (TIME_PACKETS.size() > 200) {
			TIME_PACKETS.removeFirst();
			TIME_AT.removeFirst();
		}
	}

	// ------------------------------------------------------------------ saving

	/** What a save copies on the game thread, a few chunks per tick. */
	private static final class Capture {
		final long start;
		final long end;
		final CompletableFuture<Capture> done = new CompletableFuture<>();
		final ArrayDeque<long[]> todo = new ArrayDeque<>();
		final List<ClientboundLevelChunkWithLightPacket> packets = new ArrayList<>();
		final List<Long> packetAt = new ArrayList<>();
		final List<int[]> packetPos = new ArrayList<>();
		final Set<Long> keys = new HashSet<>();
		PovTimeline timeline;
		PovWorld world;
		RegistryAccess registries;
		List<ClientboundSetTimePacket> times = new ArrayList<>();
		List<Long> timesAt = new ArrayList<>();
		final List<long[]> looks = new ArrayList<>();
		/** A world change inside the clip: when, and the world before it (its chunks lead {@link #packets}). */
		long swap;
		final List<Prev> swaps = new ArrayList<>();

		Capture(long start, long end) {
			this.start = start;
			this.end = end;
		}

		void fail(String why) {
			done.completeExceptionally(new IllegalStateException(why));
			pending = null;
		}

		/** First tick: the timeline, and the chunks to copy (around you and everyone recorded, nearest first). */
		void begin(ClientLevel level) {
			String dim = level.dimension().identifier() + "|" + level.dimensionTypeRegistration().unwrapKey().map(k -> k.identifier().toString()).orElse("");
			timeline = RING.cut(start, end, dim);
			if (timeline == null) {
				fail("nothing was recorded in the clip's time");
				return;
			}
			registries = level.registryAccess();
			// Each other player's view lead (PovTimeline.Actor.leadMs): the easing and update interval, plus half of both pings.
			ClientPacketListener net = Minecraft.getInstance().getConnection();
			int ownPing = 0;
			if (net != null && Minecraft.getInstance().player != null) {
				var mine = net.getPlayerInfo(Minecraft.getInstance().player.getUUID());
				ownPing = mine == null ? 0 : Math.max(0, mine.getLatency());
			}
			for (PovTimeline.Actor a : timeline.actors) {
				if (a.local || !a.player()) {
					continue;
				}
				var info = net == null ? null : net.getPlayerInfo(new java.util.UUID(a.uuidMost, a.uuidLeast));
				int theirPing = info == null ? 0 : Math.max(0, info.getLatency());
				a.leadMs = Math.min(400, PovTimeline.DEFAULT_LEAD_MS + (ownPing + theirPing) / 2);
			}
			for (Prev p : PREVS) {
				if (p.at > start && p.at <= end) {
					swaps.add(p);
					swap = p.at;
					for (int i = 0; i < p.chunks.size(); i++) {
						packets.add(p.chunks.get(i));
						packetAt.add(p.at - 1);
						packetPos.add(p.pos.get(i));
					}
				}
			}
			boolean exact = LOG.complete(start);
			world = new PovWorld(PovCompat.version(), dim + "|" + NO_ZOOM_SEED + "|" + level.getSeaLevel(), start, end, 0, 0,
				level.getRainLevel(1F), level.getThunderLevel(1F), exact);
			Set<Long> want = new java.util.LinkedHashSet<>();
			Minecraft mc = Minecraft.getInstance();
			int pcx = mc.player.getBlockX() >> 4;
			int pcz = mc.player.getBlockZ() >> 4;
			List<long[]> centres = new ArrayList<>();
			Set<Long> centreKeys = new HashSet<>();
			centreKeys.add(PovWorld.chunkKey(pcx, pcz));
			centres.add(new long[] {pcx, pcz});
			for (PovTimeline.Actor a : timeline.actors) {
				for (int t = 0; t < timeline.ticks(); t += 20) {
					PovTimeline.Pose p = new PovTimeline.Pose();
					timeline.sample(a, timeline.tickMs(t), p);
					if (p.present) {
						long cx = (long) Math.floor(p.x) >> 4;
						long cz = (long) Math.floor(p.z) >> 4;
						if (centreKeys.add(PovWorld.chunkKey((int) cx, (int) cz))) {
							centres.add(new long[] {cx, cz});
						}
					}
				}
			}
			List<long[]> all = new ArrayList<>();
			for (long[] c : centres) {
				for (int dx = -CHUNK_RADIUS; dx <= CHUNK_RADIUS; dx++) {
					for (int dz = -CHUNK_RADIUS; dz <= CHUNK_RADIUS; dz++) {
						long key = PovWorld.chunkKey((int) c[0] + dx, (int) c[1] + dz);
						if (want.add(key)) {
							all.add(new long[] {key, (long) dx * dx + (long) dz * dz});
						}
					}
				}
			}
			all.sort((a, b) -> Long.compare(a[1], b[1]));
			todo.addAll(all);
			// Time of day: the server's updates from just before the clip to its end.
			ClientboundSetTimePacket before = null;
			long beforeAt = 0;
			var it = TIME_AT.iterator();
			for (ClientboundSetTimePacket p : TIME_PACKETS) {
				long at = it.next()[0];
				if (at <= start) {
					before = p;
					beforeAt = at;
				} else if (at <= end) {
					times.add(p);
					timesAt.add(at);
				}
			}
			for (int i = 0; i < lookCount; i++) {
				int k = (lookNext - lookCount + i + LOOKS) % LOOKS;
				if (LOOK_AT[k] >= start - 100 && LOOK_AT[k] <= end) {
					looks.add(new long[] {LOOK_AT[k], Float.floatToIntBits(LOOK_YAW[k]), Float.floatToIntBits(LOOK_PITCH[k])});
				}
			}
			if (before != null) {
				times.add(0, before);
				timesAt.add(0, beforeAt);
			}
		}

		void step(ClientLevel level) {
			if (timeline == null) {
				begin(level);
				return; // the plan alone is this tick's work; copying starts next tick
			}
			long until = System.nanoTime() + CAPTURE_BUDGET_NS;
			while (!todo.isEmpty() && System.nanoTime() < until) {
				long key = todo.poll()[0];
				int x = PovWorld.chunkX(key);
				int z = PovWorld.chunkZ(key);
				LevelChunk chunk = level.getChunkSource().getChunk(x, z, false);
				if (chunk == null) {
					continue; // not loaded. A chunk loaded during the clip (a respawn, a teleport) is kept with its current state: an empty world is worse
				}
				packets.add(new ClientboundLevelChunkWithLightPacket(chunk, level.getLightEngine(), null, null));
				packetAt.add(System.currentTimeMillis());
				packetPos.add(new int[] {x, z});
				keys.add(key);
			}
			if (todo.isEmpty() && System.nanoTime() < until) {
				world.changes.addAll(LOG.since(swap > 0 ? swap : start, keys));
				pending = null;
				done.complete(this);
			}
		}

		/** Off the game thread: encodes the chunks and time packets and writes both files. */
		void write(Path folder) throws Exception {
			for (int i = 0; i < packets.size(); i++) {
				ClientboundLevelChunkWithLightPacket p = packets.get(i);
				RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(1 << 16), registries);
				try {
					ClientboundLevelChunkWithLightPacket.STREAM_CODEC.encode(buf, p);
					world.chunks.add(new PovWorld.Chunk(packetPos.get(i)[0], packetPos.get(i)[1], packetAt.get(i), bytes(buf)));
				} finally {
					buf.release();
				}
			}
			for (int i = 0; i < times.size(); i++) {
				RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries);
				try {
					ClientboundSetTimePacket.STREAM_CODEC.encode(buf, times.get(i));
					world.events.add(new PovWorld.Event(timesAt.get(i), EVENT_TIME, bytes(buf)));
				} finally {
					buf.release();
				}
			}
			// What was heard in the clip (PovSound): replayed from the watched player's eyes.
			PovSound.capture(start, end, world.events);
			// The particles seen in the clip (PovParticles): spawned again in the clip's world.
			PovParticles.capture(start, end, world.events, registries);
			for (Prev p : swaps) {
				world.events.add(new PovWorld.Event(p.at, EVENT_SWAP, p.dim.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
			}
			for (long[] look : looks) {
				java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(8);
				b.putInt((int) look[1]);
				b.putInt((int) look[2]);
				world.events.add(new PovWorld.Event(look[0], EVENT_LOOK, b.array()));
			}
			Files.createDirectories(folder);
			timeline.write(folder.resolve(PovViewer.TIMELINE));
			world.write(folder.resolve(PovViewer.WORLD));
		}
	}

	/** The clip engine's sidecar hook (its save worker): copies the world on the game thread, then writes here. */
	public static boolean writeSidecars(Path clipFolder, long clipStartEpochMs, long clipEndEpochMs) throws Exception {
		Minecraft mc = Minecraft.getInstance();
		CompletableFuture<Capture> started = new CompletableFuture<>();
		mc.execute(() -> {
			if (pending != null) {
				pending.fail("another save started");
			}
			pending = new Capture(clipStartEpochMs, clipEndEpochMs);
			started.complete(pending);
		});
		Capture capture = started.get(10, TimeUnit.SECONDS);
		capture.done.get(30, TimeUnit.SECONDS);
		long t0 = System.nanoTime();
		capture.write(clipFolder);
		FlintClient.LOGGER.info("Flint: POV sidecars for {}: {} actors, {} ticks, {} chunks, {} block changes, exact={} ({} ms to write)",
			clipFolder.getFileName(), capture.timeline.actors.size(), capture.timeline.ticks(), capture.world.chunks.size(),
			capture.world.changes.size(), capture.world.exact, (System.nanoTime() - t0) / 1_000_000);
		return true;
	}

	/** QA and tests (no clip engine needed): saves the last {@code seconds} into {@code folder} on a worker thread. */
	public static String qaSave(String folder, int seconds) {
		long end = System.currentTimeMillis();
		Thread t = new Thread(() -> {
			try {
				writeSidecars(Path.of(folder), end - seconds * 1000L, end);
			} catch (Exception e) {
				FlintClient.LOGGER.warn("Flint: POV QA save failed", e);
			}
		}, "Flint POV QA save");
		t.setDaemon(true);
		t.start();
		return "saving " + seconds + " s to " + folder;
	}
}

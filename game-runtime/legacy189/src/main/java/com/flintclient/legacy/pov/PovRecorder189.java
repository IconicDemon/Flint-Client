package com.flintclient.legacy.pov;

import com.flintclient.client.clips.pov.PovBlockLog;
import com.flintclient.client.clips.pov.PovRing;
import com.flintclient.client.clips.pov.PovTimeline;
import com.flintclient.client.clips.pov.PovViewer;
import com.flintclient.client.clips.pov.PovWorld;
import com.flintclient.client.control.feature.clips.ClipService;
import com.flintclient.client.control.feature.clips.Clips;
import com.flintclient.legacy.Flint;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import io.netty.buffer.Unpooled;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.block.Block;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.state.BlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.entity.Entities;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.projectile.ThrownEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.packet.s2c.play.WorldChunkS2CPacket;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.chunk.WorldChunkSection;

/**
 * POV recording on Minecraft 1.8.9 (the 26.x lines have their own): every client tick the people and things around you go
 * into a {@link PovRing} (Flashback's per-tick entity positions, {@code ActionMoveEntities}), every block the client world
 * changes goes into a {@link PovBlockLog}, and when a clip is saved the loaded chunks around you are copied in the exact form a
 * 1.8.9 server sends them ({@link WorldChunkS2CPacket#writeChunkData}: block states, block and sky light, biomes) plus their
 * block entities' NBT, a few dozen chunks per tick so the copy never costs a frame. The files are written by the clip engine's
 * save worker ({@link ClipService#addSidecarWriter}). Render thread, except {@link #save}.
 */
public final class PovRecorder189 {
	public static final String GAME_VERSION = "1.8.9";
	/** Two minutes (the longest clip) and a margin. */
	private static final int RING_TICKS = 20 * 130;
	private static final double PLAYER_RADIUS = 96;
	private static final double OTHER_RADIUS = 40;
	/** Chunks copied per tick while a save runs (each a few microseconds of array copying). */
	private static final int CHUNKS_PER_TICK = 40;
	/** The chunk radius kept for a POV (the viewer draws what the fighters could see). */
	private static final int CHUNK_RADIUS = 10;

	private static final PovRing RING = new PovRing(RING_TICKS);
	private static final PovBlockLog LOG = new PovBlockLog(1 << 17, 4096);
	private static final String[] SLOTS = new String[PovTimeline.SLOTS];
	private static final ItemStack[] PLAYER_EQ = new ItemStack[5];
	/** Per entity: the last items seen per slot (copies) and their encodings; the last metadata signature. */
	private static final Map<Integer, Seen> SEEN = new HashMap<>();
	private static ClientWorldRef lastWorld;
	private static boolean registered;
	private static volatile boolean qaForced;
	/** Change times never fall at or before a chunk's copy time in the same millisecond. */
	private static long minNextEpoch;
	private static Job job;

	private static final class Seen {
		final ItemStack[] stacks = new ItemStack[PovTimeline.SLOTS];
		final String[] items = new String[PovTimeline.SLOTS];
		int metaSig = Integer.MIN_VALUE;
		String textures;
		int lastTick;
	}

	/** Identity of the world being recorded (a new one starts the ring over). */
	private static final class ClientWorldRef {
		final World world;

		ClientWorldRef(World world) {
			this.world = world;
		}
	}

	/** A save in progress: the timeline cut, then chunks copied over a few ticks. */
	private static final class Job {
		final long from;
		final long to;
		final CompletableFuture<Object[]> done = new CompletableFuture<>();
		PovTimeline timeline;
		final List<long[]> pending = new ArrayList<>();
		final List<PovWorld.Chunk> chunks = new ArrayList<>();
		final Set<Long> keys = new HashSet<>();
		long dayStart;
		long dayEnd;
		float rain;
		float thunder;
		String dimension;

		Job(long from, long to) {
			this.from = from;
			this.to = to;
		}
	}

	private PovRecorder189() {
	}

	/** QA: records without the clip engine. */
	public static String qaRecord() {
		qaForced = true;
		return "recording";
	}

	/** Whether recording is on, as of this tick (the block hooks read it without asking the engine). */
	private static boolean on;
	/** When the block log started for this world (wall clock; 0 = not yet). */
	private static long onSince;

	private static boolean recording() {
		if (qaForced) {
			return true;
		}
		ClipService service = Clips.service();
		return service != null && service.settings().enabled();
	}

	// ---- per tick ----

	/** End of a client tick. */
	public static void tick(Minecraft mc) {
		if (!registered) {
			ClipService service = Clips.service();
			if (service != null) {
				registered = true;
				service.addSidecarWriter(PovRecorder189::save);
			}
		}
		if (mc.world == null || mc.player == null) {
			if (lastWorld != null) {
				reset();
			}
			failJob("left the world before the POV data was copied");
			return;
		}
		if (lastWorld == null || lastWorld.world != mc.world) {
			reset();
			lastWorld = new ClientWorldRef(mc.world);
		}
		boolean was = on;
		on = recording();
		if (!on) {
			return;
		}
		if (!was || onSince == 0) {
			// Block changes are logged from now on: a clip starting earlier than this can't be rolled back exactly.
			onSince = System.currentTimeMillis();
		}
		try {
			record(mc);
			if (job != null) {
				copyChunks(mc);
			}
		} catch (RuntimeException e) {
			Flint.LOG.warn("Flint: POV recording failed this tick", e);
			failJob("POV recording failed");
		}
	}

	private static void reset() {
		RING.clear();
		LOG.clear();
		SEEN.clear();
		lastWorld = null;
		onSince = 0;
	}

	private static void record(Minecraft mc) {
		long now = System.currentTimeMillis();
		RING.beginTick(now);
		PlayerEntity me = mc.player;
		// You first, then players by distance, then the rest (mobs, arrows, items) by distance, up to the ring's limit.
		List<Entity> near = new ArrayList<>();
		for (Entity e : mc.world.getEntities()) {
			if (e == me || e.removed) {
				continue;
			}
			double d = e.squaredDistanceTo(me);
			boolean player = e instanceof PlayerEntity;
			if (d > (player ? PLAYER_RADIUS * PLAYER_RADIUS : OTHER_RADIUS * OTHER_RADIUS)) {
				continue;
			}
			if (player || e instanceof LivingEntity || e instanceof ArrowEntity || e instanceof ThrownEntity || e instanceof ItemEntity) {
				near.add(e);
			}
		}
		near.sort((a, b) -> {
			boolean pa = a instanceof PlayerEntity;
			boolean pb = b instanceof PlayerEntity;
			if (pa != pb) {
				return pa ? -1 : 1;
			}
			return Double.compare(a.squaredDistanceTo(me), b.squaredDistanceTo(me));
		});
		add(mc, me, true);
		for (Entity e : near) {
			if (RING.full()) {
				break;
			}
			add(mc, e, false);
		}
		// Forget entities gone for a while (their copies of items).
		if ((mc.world.getTime() & 255) == 0) {
			int t = mc.player.ticks;
			SEEN.values().removeIf(s -> t - s.lastTick > 20 * 150);
		}
	}

	private static void add(Minecraft mc, Entity e, boolean local) {
		boolean player = e instanceof PlayerEntity;
		String key;
		String name;
		String type;
		long most = 0;
		long least = 0;
		if (player) {
			GameProfile profile = ((PlayerEntity) e).getGameProfile();
			key = "p:" + profile.getId();
			name = profile.getName();
			type = "minecraft:player";
			most = profile.getId().getMostSignificantBits();
			least = profile.getId().getLeastSignificantBits();
		} else {
			key = "e:" + e.getNetworkId();
			String k = Entities.getKey(e);
			type = "minecraft:" + (k == null ? "unknown" : k.toLowerCase(java.util.Locale.ROOT));
			name = e.getName();
		}
		int id = RING.id(key, name, type, most, least, local);
		Seen seen = SEEN.computeIfAbsent(e.getNetworkId(), k -> new Seen());
		seen.lastTick = mc.player.ticks;
		// Equipment: held, then boots, legs, chest, helmet (1.8.9's order) into the shared slot order; an item on the ground
		// carries its stack in the main hand.
		// A player's getEquipment() is its armour only on 1.8.9: the held item comes from the inventory.
		ItemStack[] eq;
		if (e instanceof ItemEntity) {
			eq = new ItemStack[] {((ItemEntity) e).getItem()};
		} else if (e instanceof PlayerEntity) {
			PlayerEntity p = (PlayerEntity) e;
			ItemStack[] armor = p.inventory.armor;
			eq = PLAYER_EQ;
			eq[0] = p.getItemInHand();
			System.arraycopy(armor, 0, eq, 1, 4);
		} else {
			eq = e.getEquipment();
		}
		for (int s = 0; s < PovTimeline.HOTBAR; s++) {
			ItemStack now = null;
			if (eq != null) {
				int idx = s == PovTimeline.MAINHAND ? 0 : s == PovTimeline.FEET ? 1 : s == PovTimeline.LEGS ? 2 : s == PovTimeline.CHEST ? 3
					: s == PovTimeline.HEAD ? 4 : -1;
				now = idx >= 0 && idx < eq.length ? eq[idx] : null;
			}
			if (seen.items[s] == null || !ItemStack.matches(now, seen.stacks[s])) {
				seen.stacks[s] = now == null ? null : now.copy();
				seen.items[s] = encodeItem(now);
			}
			SLOTS[s] = seen.items[s];
		}
		if (local && e instanceof PlayerEntity) {
			// Your own HUD: the hotbar (encoded on change) and food / saturation / XP / selected slot / game mode.
			PlayerEntity p = (PlayerEntity) e;
			for (int i = 0; i < 9; i++) {
				int s = PovTimeline.HOTBAR + i;
				ItemStack now = p.inventory.items[i];
				if (seen.items[s] == null || !ItemStack.matches(now, seen.stacks[s])) {
					seen.stacks[s] = now == null ? null : now.copy();
					seen.items[s] = encodeItem(now);
				}
				SLOTS[s] = seen.items[s];
			}
			int mode = mc.interactionManager == null || mc.interactionManager.getGameMode() == null ? -1 : mc.interactionManager.getGameMode().getId();
			String hud = PovTimeline.hud(p.getHungerManager().getFoodLevel(), p.getHungerManager().getSaturationLevel(), p.xpLevel,
				p.xpProgress, p.inventory.selectedSlot, mode);
			if (!hud.equals(seen.items[PovTimeline.HUD])) {
				seen.items[PovTimeline.HUD] = hud;
			}
			SLOTS[PovTimeline.HUD] = seen.items[PovTimeline.HUD];
		} else {
			java.util.Arrays.fill(SLOTS, PovTimeline.HOTBAR, PovTimeline.SLOTS, "");
		}
		int flags = 0;
		if (e.isSneaking()) {
			flags |= PovTimeline.CROUCHING;
		}
		if (e.isSprinting()) {
			flags |= PovTimeline.SPRINTING;
		}
		if (e.onGround) {
			flags |= PovTimeline.ON_GROUND;
		}
		if (e.isInvisible()) {
			flags |= PovTimeline.INVISIBLE;
		}
		float attack = 0;
		int hurt = 0;
		float headYaw = e.yaw;
		float bodyYaw = e.yaw;
		if (e instanceof LivingEntity) {
			LivingEntity l = (LivingEntity) e;
			flags |= PovTimeline.LIVING;
			attack = l.attackAnimationProgress;
			hurt = l.damagedTimer;
			headYaw = l.headYaw;
			bodyYaw = l.bodyYaw;
		}
		String meta = meta(mc, e, seen, player);
		RING.add(id, e.x, e.y, e.z, e.yaw, e.pitch, headYaw, bodyYaw, e.getEyeHeight(), attack, hurt, flags, SLOTS, meta);
	}

	/**
	 * 1.8.9's metadata keyframe, only when it changed: the entity's synced data as the server sends it (flags, skin layers,
	 * health, arrows...), base64 after "d=", and for players their skin ("t=" textures value, "s=" signature).
	 */
	private static String meta(Minecraft mc, Entity e, Seen seen, boolean player) {
		net.minecraft.entity.data.SyncedData data = e.getSyncedData();
		int sig = data.getByte(0);
		if (player) {
			sig = sig * 31 + data.getByte(10);
			sig = sig * 31 + data.getByte(9);
		}
		if (e instanceof LivingEntity) {
			sig = sig * 31 + Float.floatToIntBits(((LivingEntity) e).getHealth());
		}
		if (player && seen.textures == null) {
			seen.textures = textures(mc, (PlayerEntity) e);
		}
		if (seen.textures != null) {
			sig ^= seen.textures.hashCode();
		}
		if (sig == seen.metaSig) {
			return null;
		}
		seen.metaSig = sig;
		try {
			PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
			net.minecraft.entity.data.SyncedData.write(data.getAll(), buf);
			byte[] bytes = new byte[buf.readableBytes()];
			buf.readBytes(bytes);
			StringBuilder out = new StringBuilder("d=").append(Base64.getEncoder().encodeToString(bytes));
			if (player && !seen.textures.isEmpty()) {
				out.append(';').append(seen.textures);
			}
			return out.toString();
		} catch (IOException | RuntimeException ex) {
			return null;
		}
	}

	private static String textures(Minecraft mc, PlayerEntity p) {
		GameProfile profile = p.getGameProfile();
		if (mc.getNetworkHandler() != null) {
			PlayerInfo info = mc.getNetworkHandler().getOnlinePlayer(profile.getId());
			if (info != null && info.getProfile() != null) {
				profile = info.getProfile();
			}
		}
		for (Property tex : profile.getProperties().get("textures")) {
			return "t=" + tex.getValue() + (tex.hasSignature() ? ";s=" + tex.getSignature() : "");
		}
		return "";
	}

	/** An item as base64 NBT ("" when empty). */
	static String encodeItem(ItemStack stack) {
		if (stack == null || stack.getItem() == null) {
			return "";
		}
		try {
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			NbtIo.write(stack.writeNbt(new NbtCompound()), new DataOutputStream(bytes));
			return Base64.getEncoder().encodeToString(bytes.toByteArray());
		} catch (IOException e) {
			return "";
		}
	}

	// ---- block changes (from the chunk hooks) ----

	private static boolean logging(World world) {
		return on && world != null && world.isClient && lastWorld != null && lastWorld.world == world;
	}

	private static long epoch() {
		return Math.max(System.currentTimeMillis(), minNextEpoch);
	}

	/** WorldChunk.setBlockState changed a block. */
	public static void blockChanged(WorldChunk chunk, World world, BlockPos pos, BlockState before, BlockState after) {
		if (!logging(world)) {
			return;
		}
		LOG.change(pos.toLong(), PovWorld.chunkKey(chunk.chunkX, chunk.chunkZ), Block.STATE_REGISTRY.getId(before),
			Block.STATE_REGISTRY.getId(after), epoch());
	}

	/** WorldChunk.update is about to load data: a full one is a (re)load; a partial one is logged block by block. */
	public static char[][] beforeUpdate(WorldChunk chunk, World world, int mask, boolean full) {
		if (!logging(world)) {
			return null;
		}
		if (full) {
			LOG.chunkLoaded(PovWorld.chunkKey(chunk.chunkX, chunk.chunkZ), epoch());
			return null;
		}
		WorldChunkSection[] sections = chunk.getSections();
		char[][] old = new char[16][];
		for (int j = 0; j < 16; j++) {
			if ((mask & 1 << j) != 0) {
				old[j] = sections[j] == null ? new char[4096] : sections[j].getBlockStates().clone();
			}
		}
		return old;
	}

	public static void afterUpdate(WorldChunk chunk, char[][] old) {
		if (old == null) {
			return;
		}
		WorldChunkSection[] sections = chunk.getSections();
		long key = PovWorld.chunkKey(chunk.chunkX, chunk.chunkZ);
		long now = epoch();
		for (int j = 0; j < 16; j++) {
			if (old[j] == null) {
				continue;
			}
			char[] after = sections[j] == null ? new char[4096] : sections[j].getBlockStates();
			for (int k = 0; k < 4096; k++) {
				if (after[k] != old[j][k]) {
					int x = (chunk.chunkX << 4) + (k & 15);
					int y = (j << 4) + (k >> 8);
					int z = (chunk.chunkZ << 4) + (k >> 4 & 15);
					LOG.change(new BlockPos(x, y, z).toLong(), key, old[j][k], after[k], now);
				}
			}
		}
	}

	// ---- save ----

	/** QA: saves the last {@code seconds} of POV data into a folder (as the clip engine's save does). */
	/** Your view's yaw and pitch on one rendered frame (two floats), as on the other lines: the own POV's camera as drawn. */
	static final int EVENT_LOOK = 9;
	private static final int LOOKS = 1 << 15;
	private static final long[] LOOK_AT = new long[LOOKS];
	private static final float[] LOOK_YAW = new float[LOOKS];
	private static final float[] LOOK_PITCH = new float[LOOKS];
	private static int lookNext;
	private static int lookCount;

	/** Each rendered frame of the live world: your camera's yaw and pitch at the frame's partial tick. */
	public static synchronized void lookFrame(float tickDelta) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.world == null) {
			return;
		}
		LOOK_AT[lookNext] = System.currentTimeMillis();
		LOOK_YAW[lookNext] = mc.player.lastYaw + (mc.player.yaw - mc.player.lastYaw) * tickDelta;
		LOOK_PITCH[lookNext] = mc.player.lastPitch + (mc.player.pitch - mc.player.lastPitch) * tickDelta;
		lookNext = (lookNext + 1) % LOOKS;
		lookCount = Math.min(LOOKS, lookCount + 1);
	}

	private static synchronized void captureLooks(long from, long to, java.util.List<PovWorld.Event> events) {
		for (int i = 0; i < lookCount; i++) {
			int k = (lookNext - lookCount + i + LOOKS) % LOOKS;
			if (LOOK_AT[k] >= from - 100 && LOOK_AT[k] <= to) {
				java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(8);
				b.putFloat(LOOK_YAW[k]);
				b.putFloat(LOOK_PITCH[k]);
				events.add(new PovWorld.Event(LOOK_AT[k], EVENT_LOOK, b.array()));
			}
		}
	}

	public static String qaSave(String folder, int seconds) throws Exception {
		long to = System.currentTimeMillis();
		Path dir = Path.of(folder);
		Files.createDirectories(dir);
		CompletableFuture.runAsync(() -> {
			try {
				save(dir, to - seconds * 1000L, to);
				Flint.LOG.info("Flint: POV QA save done in {}", dir);
			} catch (Exception e) {
				Flint.LOG.warn("Flint: POV QA save failed", e);
			}
		});
		return "saving " + seconds + " s into " + dir;
	}

	/**
	 * The clip engine's sidecar writer (its save worker): asks the render thread for the timeline and the chunk copies, then
	 * writes {@value PovViewer#TIMELINE} and {@value PovViewer#WORLD} into the clip's folder.
	 */
	public static boolean save(Path clipFolder, long fromEpochMs, long toEpochMs) throws Exception {
		Minecraft mc = Minecraft.getInstance();
		Job j = new Job(fromEpochMs, toEpochMs);
		mc.executeTask(() -> start(mc, j));
		Object[] out = j.done.get(30, TimeUnit.SECONDS);
		PovTimeline timeline = (PovTimeline) out[0];
		PovWorld world = (PovWorld) out[1];
		if (timeline == null) {
			return false;
		}
		timeline.write(clipFolder.resolve(PovViewer.TIMELINE));
		if (world != null) {
			world.write(clipFolder.resolve(PovViewer.WORLD));
		}
		return true;
	}

	private static void start(Minecraft mc, Job j) {
		if (mc.world == null || mc.player == null || !recording()) {
			j.done.complete(new Object[] {null, null});
			return;
		}
		if (job != null) {
			job.done.completeExceptionally(new IllegalStateException("another clip was saved"));
		}
		int dim = mc.world.dimension.getId();
		j.dimension = dim == -1 ? "minecraft:the_nether" : dim == 1 ? "minecraft:the_end" : "minecraft:overworld";
		j.timeline = RING.cut(j.from, j.to, j.dimension);
		if (j.timeline == null) {
			j.done.complete(new Object[] {null, null});
			return;
		}
		j.dayEnd = mc.world.getTimeOfDay();
		j.dayStart = j.dayEnd - Math.max(0, (System.currentTimeMillis() - j.from) / 50);
		j.rain = mc.world.getRain(1F);
		j.thunder = mc.world.getThunder(1F);
		int cx = ((int) Math.floor(mc.player.x)) >> 4;
		int cz = ((int) Math.floor(mc.player.z)) >> 4;
		int r = Math.min(CHUNK_RADIUS, mc.options.viewDistance + 1);
		// Nearest first, so the fight's own chunks are copied in the first tick.
		List<long[]> order = new ArrayList<>();
		for (int dx = -r; dx <= r; dx++) {
			for (int dz = -r; dz <= r; dz++) {
				order.add(new long[] {cx + dx, cz + dz, dx * dx + dz * dz});
			}
		}
		order.sort((a, b) -> Long.compare(a[2], b[2]));
		j.pending.addAll(order);
		job = j;
		copyChunks(mc);
	}

	private static void copyChunks(Minecraft mc) {
		Job j = job;
		int copied = 0;
		while (!j.pending.isEmpty() && copied < CHUNKS_PER_TICK) {
			long[] c = j.pending.remove(0);
			int x = (int) c[0];
			int z = (int) c[1];
			long key = PovWorld.chunkKey(x, z);
			// A chunk (re)loaded during the clip (a respawn, a teleport) is kept with its current state: an empty world is worse.
			WorldChunk chunk = mc.world.getChunkAt(x, z);
			if (chunk.isEmpty()) {
				continue;
			}
			long now = System.currentTimeMillis();
			j.chunks.add(new PovWorld.Chunk(x, z, now, PovChunks189.encode(chunk, !mc.world.dimension.hasNoSky(),
				mc.world.getData().getGeneratorType().getKey())));
			j.keys.add(key);
			minNextEpoch = now + 1;
			copied++;
		}
		if (j.pending.isEmpty()) {
			job = null;
			PovWorld world = new PovWorld(GAME_VERSION, j.dimension, j.from, j.to, j.dayStart, j.dayEnd, j.rain, j.thunder,
				LOG.complete(j.from) && onSince != 0 && onSince <= j.from);
			world.chunks.addAll(j.chunks);
			world.changes.addAll(LOG.since(j.from, j.keys));
			// What was heard in the clip (PovSound189), replayed from the watched player's eyes.
			PovSound189.capture(j.from, j.to, world.events);
			PovParticles189.capture(j.from, j.to, world.events);
			captureLooks(j.from, j.to, world.events);
			j.done.complete(new Object[] {j.timeline, world});
		}
	}

	private static void failJob(String why) {
		if (job != null) {
			job.done.completeExceptionally(new IllegalStateException(why));
			job = null;
		}
	}
}

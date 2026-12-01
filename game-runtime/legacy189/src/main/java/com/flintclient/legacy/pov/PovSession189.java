package com.flintclient.legacy.pov;

import com.flintclient.client.clips.pov.PovTimeline;
import com.flintclient.client.clips.pov.PovWorld;
import com.flintclient.legacy.Flint;
import com.flintclient.legacy.mixin.pov.PovGameRendererAccess;
import com.flintclient.legacy.mixin.pov.PovItemInHandAccess;
import com.flintclient.legacy.mixin.pov.PovNetworkHandlerAccess;
import com.flintclient.legacy.mixin.pov.PovWorldRendererAccess;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import io.netty.buffer.Unpooled;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.block.Block;
import net.minecraft.client.ClientPlayerInteractionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleManager;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.client.entity.living.player.RemoteClientPlayerEntity;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.client.network.handler.ClientPlayNetworkHandler;
import net.minecraft.client.render.world.RenderChunk;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entities;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.data.SyncedData;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.world.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.Difficulty;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.gen.WorldGeneratorType;

/**
 * A clip re-rendered from a recorded player's eyes on Minecraft 1.8.9: a separate {@link ClientWorld} built from the clip's
 * saved chunks (rolled back to the clip's first moment with the block log, then played forward), the recorded people and things
 * as client-only copies placed every frame from the timeline (never ticked, never in the live world), and the camera at the
 * chosen one's eyes.
 *
 * <p>The way ReplayMod 1.8.9 shows a replay is to make the replay's world {@code mc.theWorld} and put the camera on the
 * spectated entity ({@code ReplayHandler.spectateEntity}, {@code mc.setRenderViewEntity}). Here the live world must keep
 * running underneath (a POV can be watched in game, connected to a server), so the clip's world is Minecraft's world only for
 * the few calls that draw it ({@link #draw}): {@code mc.world}, the player, the camera, the interaction manager and the
 * particle engine are swapped in and back around {@code GameRenderer.renderWorld}, and the live world is not drawn meanwhile
 * (the POV covers the screen). The world renderer itself draws the clip's world while a POV is open and goes back to the live
 * world when it closes (a full re-mesh, as after a dimension change). Render thread.
 */
public final class PovSession189 {
	private static PovSession189 current;
	private static final Map<String, String> ENTITY_KEYS = new HashMap<>();

	final PovTimeline timeline;
	final PovWorld saved;
	final String clipTitle;
	final ClientWorld world;
	private final ClientPlayNetworkHandler net;
	private final ClientPlayerInteractionManager interaction;
	private final ParticleManager particles;
	private final List<PovWorld.Change> during;
	private int applied;
	/** Per actor (timeline order): its copy, walk animation per tick, and what was last applied. */
	private final Actor[] actors;
	private Actor who;
	private CameraPlayer camera;
	private final PovTimeline.Pose pose = new PovTimeline.Pose();
	private final Map<String, ItemStack> items = new HashMap<>();
	private double ms;
	private boolean drawing;
	private boolean closed;
	private int nextId = -1000;

	private static final class Actor {
		final PovTimeline.Actor a;
		final float[] speed;
		final float[] progress;
		final float[] walk;
		final float[] bob;
		final float[] fov;
		Entity copy;
		boolean inWorld;
		int equipTick = -1;
		String meta = "";

		Actor(PovTimeline.Actor a, int n) {
			this.a = a;
			speed = new float[n];
			progress = new float[n];
			walk = new float[n];
			bob = new float[n];
			fov = new float[n];
		}
	}

	/** The POV camera: a local player (the first-person hand, the HUD's player) at the recorded eye height. */
	private static final class CameraPlayer extends LocalClientPlayerEntity {
		float eye = 1.62F;

		CameraPlayer(Minecraft mc, ClientWorld world, ClientPlayNetworkHandler net) {
			super(mc, world, net, null);
		}

		@Override
		public float getEyeHeight() {
			return eye;
		}

		@Override
		public boolean isSpectator() {
			return false;
		}
	}

	PovSession189(PovTimeline timeline, PovWorld saved, String clipTitle, String whoKey) throws IOException {
		this.timeline = timeline;
		this.saved = saved;
		this.clipTitle = clipTitle;
		Minecraft mc = Minecraft.getInstance();
		int dim = saved.dimension.endsWith("the_nether") ? -1 : saved.dimension.endsWith("the_end") ? 1 : 0;
		PovTimeline.Actor first = timeline.actor(whoKey) != null ? timeline.actor(whoKey) : timeline.local();
		GameProfile viewer = new GameProfile(new UUID(first.uuidMost, first.uuidLeast), first.name);
		net = new ClientPlayNetworkHandler(mc, null, null, viewer);
		world = new ClientWorld(net, new WorldSettings(0L, WorldSettings.GameMode.SURVIVAL, false, false, worldType(saved)), dim,
			Difficulty.NORMAL, mc.profiler);
		interaction = new ClientPlayerInteractionManager(mc, net);
		particles = new ParticleManager(world, mc.getTextureManager());
		// The saved chunks exactly as they were copied, their block entities, then every later change undone: the clip's start.
		List<NbtCompound> blockEntities = new ArrayList<>();
		for (PovWorld.Chunk c : saved.chunks) {
			PovChunks189.load(world, c.x, c.z, c.data, blockEntities);
		}
		for (NbtCompound nbt : blockEntities) {
			PovChunks189.applyBlockEntity(world, nbt);
		}
		for (long[] undo : saved.rollback()) {
			world.setBlockState(BlockPos.fromLong(undo[0]), Block.STATE_REGISTRY.get((int) undo[1]), 3);
		}
		during = saved.during();
		world.setRain(saved.rain);
		world.setThunder(saved.thunder);
		// The players' skins, as the server's player list gave them (the live list's entry when it still has them).
		ClientPlayNetworkHandler live = mc.getNetworkHandler();
		actors = new Actor[timeline.actors.size()];
		for (int i = 0; i < actors.length; i++) {
			PovTimeline.Actor a = timeline.actors.get(i);
			actors[i] = new Actor(a, timeline.ticks());
			precompute(actors[i]);
			if (a.player()) {
				UUID id = new UUID(a.uuidMost, a.uuidLeast);
				PlayerInfo info = live == null ? null : live.getOnlinePlayer(id);
				if (info == null) {
					info = new PlayerInfo(profile(a));
				}
				((PovNetworkHandlerAccess) net).flint$povPlayers().put(id, info);
			}
		}
		switchTo(first.key);
	}

	/** The recorded world's type (its horizon and void fog depend on it). */
	private static WorldGeneratorType worldType(PovWorld saved) throws IOException {
		WorldGeneratorType type = saved.chunks.isEmpty() ? null : WorldGeneratorType.byKey(PovChunks189.worldType(saved.chunks.get(0).data));
		return type == null ? WorldGeneratorType.DEFAULT : type;
	}

	/** Whether a POV frame is being drawn (no block outline: the viewer's aim isn't the recorded player's). */
	/** A POV is open (Flint's live HUD widgets stay out of it). */
	public static boolean open() {
		return current != null;
	}

	public static boolean drawingPov() {
		PovSession189 s = current;
		return s != null && s.drawing;
	}

	static PovSession189 current() {
		return current;
	}

	static void begin(PovSession189 session) {
		if (current != null) {
			current.close();
		}
		current = session;
		PovSound189.load(session.saved);
		PovParticles189.load(session.saved);
	}

	/** Whether the live world is hidden this frame (a POV covers the screen and draws the clip's world itself). */
	public static boolean hidesLiveWorld() {
		PovSession189 s = current;
		return s != null && !s.drawing;
	}

	/** Every client tick (the live game's). */
	public static void tick() {
		// Nothing ticks in the clip's world: every frame is placed from the recording.
	}

	PovTimeline.Actor who() {
		return who.a;
	}

	double durationMs() {
		return timeline.seconds() * 1000.0;
	}

	double timeMs() {
		return ms;
	}

	/** The watched player's copy in the clip's world (the sound listener follows it), or null. */
	Entity watchedCopy() {
		return who == null ? null : who.copy;
	}

	/** While the clip plays: its sounds up to the current time (PovSound189). */
	void playSounds() {
		PovSound189.play(timeline.wallMs(Math.floor(ms)));
	}

	// ---- actors ----

	/** The walk animation, view bobbing and sprint FOV per tick, worked out from the recorded movement as Minecraft does. */
	private void precompute(Actor x) {
		PovTimeline.Pose p = new PovTimeline.Pose();
		double px = 0;
		double pz = 0;
		boolean had = false;
		float speed = 0;
		float progress = 0;
		float walk = 0;
		float bob = 0;
		float fov = 1;
		for (int t = 0; t < timeline.ticks(); t++) {
			timeline.sample(x.a, timeline.tickMs(t), p);
			if (!p.present) {
				had = false;
				continue;
			}
			double dx = had ? p.x - px : 0;
			double dz = had ? p.z - pz : 0;
			float moved = MathHelper.sqrt(dx * dx + dz * dz);
			speed += (Math.min(1F, moved * 4F) - speed) * 0.4F;
			progress += speed;
			walk += moved * 0.6F;
			float b = p.has(PovTimeline.ON_GROUND) ? Math.min(0.1F, moved) : 0F;
			bob += (b - bob) * 0.4F;
			fov += ((p.has(PovTimeline.SPRINTING) ? 1.15F : 1F) - fov) * 0.5F;
			x.speed[t] = speed;
			x.progress[t] = progress;
			x.walk[t] = walk;
			x.bob[t] = bob;
			x.fov[t] = fov;
			px = p.x;
			pz = p.z;
			had = true;
		}
	}

	private static GameProfile profile(PovTimeline.Actor a) {
		GameProfile profile = new GameProfile(new UUID(a.uuidMost, a.uuidLeast), a.name);
		String meta = a.metaAt(Integer.MAX_VALUE);
		String tex = null;
		String sig = null;
		for (String part : meta.split(";")) {
			if (part.startsWith("t=")) {
				tex = part.substring(2);
			} else if (part.startsWith("s=")) {
				sig = part.substring(2);
			}
		}
		if (tex != null) {
			profile.getProperties().put("textures", sig == null ? new Property("textures", tex) : new Property("textures", tex, sig));
		}
		return profile;
	}

	/** Watch from someone else's eyes: they become the camera, the one before a copy again. */
	void switchTo(String key) {
		Minecraft mc = Minecraft.getInstance();
		for (Actor x : actors) {
			remove(x);
		}
		who = actors[0];
		for (Actor x : actors) {
			if (x.a.key.equals(key)) {
				who = x;
			}
		}
		for (Actor x : actors) {
			x.copy = x == who ? null : create(x.a);
			x.equipTick = -1;
			x.meta = "";
		}
		// The camera is the watched player (its own profile: the first-person arm wears their skin); its connection lists everyone.
		ClientPlayNetworkHandler eyes = new ClientPlayNetworkHandler(mc, null, null,
			new GameProfile(new UUID(who.a.uuidMost, who.a.uuidLeast), who.a.name));
		((PovNetworkHandlerAccess) eyes).flint$povPlayers().putAll(((PovNetworkHandlerAccess) net).flint$povPlayers());
		camera = new CameraPlayer(mc, world, eyes);
		who.copy = camera;
		// setGameMode also sets mc.player's abilities: the camera's, for this call (at the title screen there is no player).
		LocalClientPlayerEntity livePlayer = mc.player;
		mc.player = camera;
		try {
			interaction.setGameMode(who.a.player() ? WorldSettings.GameMode.SURVIVAL : WorldSettings.GameMode.SPECTATOR);
		} finally {
			mc.player = livePlayer;
		}
		place(ms);
	}

	private Entity create(PovTimeline.Actor a) {
		if (a.player()) {
			return new RemoteClientPlayerEntity(world, new GameProfile(new UUID(a.uuidMost, a.uuidLeast), a.name));
		}
		String key = entityKey(a.type);
		return key == null ? null : Entities.createSilently(key, world);
	}

	private static String entityKey(String type) {
		if (ENTITY_KEYS.isEmpty()) {
			for (int id = 0; id < 256; id++) {
				String k = Entities.getKey(id);
				if (k != null) {
					ENTITY_KEYS.put(k.toLowerCase(Locale.ROOT), k);
				}
			}
		}
		String name = type.startsWith("minecraft:") ? type.substring(10) : type;
		return ENTITY_KEYS.get(name);
	}

	/** ClientWorld's entity lookup asks mc.player's id: at the title screen there is none, so the camera stands in for the call. */
	private void withPlayer(Runnable call) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player != null || camera == null) {
			call.run();
			return;
		}
		mc.player = camera;
		try {
			call.run();
		} finally {
			mc.player = null;
		}
	}

	/** Out of sight (1.8.9 draws entities by the chunk section they are listed in): someone not there at this moment. */
	private void hide(Actor x) {
		if (x.copy != null) {
			unchunk(x.copy);
		}
	}

	/** Out of the world for good (switching who is watched, closing). */
	private void remove(Actor x) {
		hide(x);
		if (x.copy != null && x.inWorld) {
			Entity gone = x.copy;
			withPlayer(() -> world.removeEntity(gone.getNetworkId()));
		}
		x.inWorld = false;
	}

	// ---- time ----

	/** Moves the clip to a time: blocks changed or put back, everyone placed. */
	void seek(double toMs) {
		ms = Math.max(0, Math.min(durationMs(), toMs));
		long at = timeline.wallMs(Math.floor(ms));
		// The clip's particles as its time passes them (also in an export: its frames step the time).
		PovParticles189.play(at, particles);
		while (applied < during.size() && during.get(applied).epochMs <= at) {
			PovWorld.Change c = during.get(applied++);
			world.setBlockState(BlockPos.fromLong(c.pos), Block.STATE_REGISTRY.get(c.after), 3);
		}
		while (applied > 0 && during.get(applied - 1).epochMs > at) {
			PovWorld.Change c = during.get(--applied);
			world.setBlockState(BlockPos.fromLong(c.pos), Block.STATE_REGISTRY.get(c.before), 3);
		}
		double span = Math.max(1, saved.clipEndEpochMs - saved.clipStartEpochMs);
		world.setTimeOfDay(saved.dayTimeStart + (long) ((saved.dayTimeEnd - saved.dayTimeStart) * Math.min(1, ms / span)));
		// The sky light the world subtracts at this time of day (Minecraft works it out each tick; nothing ticks here).
		world.initAmbientDarkness();
		place(ms);
	}

	private java.util.List<PovWorld.Event> looks;
	private int lookAt;
	private int looksUsed;

	/** QA: how many frames the own camera took from the per-frame record. */
	public static String qaLooks() {
		PovSession189 s = current;
		return s == null ? "no session" : "own camera frames used " + s.looksUsed + " of " + (s.looks == null ? 0 : s.looks.size()) + " recorded";
	}

	/** Your recorded view at a playback moment: the frames around its clock time, interpolated (yaw the short way). */
	private void look(double ms, PovTimeline.Pose p) {
		if (looks == null) {
			looks = new java.util.ArrayList<>();
			for (PovWorld.Event e : saved.events) {
				if (e.kind == PovRecorder189.EVENT_LOOK && e.data.length == 8) {
					looks.add(e);
				}
			}
			looks.sort((a, b) -> Long.compare(a.epochMs, b.epochMs));
			org.apache.logging.log4j.LogManager.getLogger("Flint").info("Flint: POV own camera from " + looks.size() + " recorded frames");
		}
		int n = looks.size();
		if (n == 0) {
			return;
		}
		long wall = timeline.wallMs(ms);
		if (lookAt >= n || looks.get(lookAt).epochMs > wall) {
			lookAt = 0;
		}
		while (lookAt + 1 < n && looks.get(lookAt + 1).epochMs <= wall) {
			lookAt++;
		}
		PovWorld.Event a = looks.get(lookAt);
		PovWorld.Event b = lookAt + 1 < n ? looks.get(lookAt + 1) : a;
		if (wall < a.epochMs - 200 || wall > b.epochMs + 200) {
			return;
		}
		java.nio.ByteBuffer ba = java.nio.ByteBuffer.wrap(a.data);
		java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(b.data);
		float ya = ba.getFloat();
		float pa = ba.getFloat();
		float yb = bb.getFloat();
		float pb = bb.getFloat();
		float f = b.epochMs == a.epochMs ? 0F : (float) Math.max(0, Math.min(1, (wall - a.epochMs) / (double) (b.epochMs - a.epochMs)));
		p.yaw = PovTimeline.lerpDegrees(ya, yb, f);
		p.headYaw = p.yaw;
		p.pitch = pa + (pb - pa) * f;
		looksUsed++;
	}

	private void place(double at) {
		for (Actor x : actors) {
			if (x.copy == null) {
				continue;
			}
			// Another player's POV plays as far ahead as the recording client saw them late (PovTimeline.Actor.leadMs): their view as
			// it was on their own screen, not the client's easing and the network behind it.
			timeline.sample(x.a, x == who && !x.a.local ? at + (x.a.leadMs > 0 ? x.a.leadMs : PovTimeline.DEFAULT_LEAD_MS) : at, pose);
			if (x == who && x.a.local && pose.present) {
				look(at, pose); // your own camera exactly as it was on screen, frame by frame
			}
			if (x == who) {
				outOfView = !pose.present;
				if (!pose.present) {
					int near = timeline.nearestPresent(x.a, pose.tick);
					if (near >= 0) {
						timeline.sample(x.a, timeline.tickMs(near), pose); // held where last (or next) recorded
					}
				}
			}
			if (!pose.present) {
				hide(x);
				continue;
			}
			Entity e = x.copy;
			int t0 = pose.tick;
			int t1 = Math.min(timeline.ticks() - 1, t0 + 1);
			double span = timeline.tickMs(t1) - timeline.tickMs(t0);
			float f = span <= 0 ? 0F : (float) Math.max(0, Math.min(1, (at - timeline.tickMs(t0)) / span));
			if (!x.a.presentAt(t1)) {
				t1 = t0;
			}
			e.setPosition(pose.x, pose.y, pose.z);
			e.lastX = e.prevX = pose.x;
			e.lastY = e.prevY = pose.y;
			e.lastZ = e.prevZ = pose.z;
			e.yaw = e.lastYaw = pose.yaw;
			e.pitch = e.lastPitch = pose.pitch;
			e.onGround = pose.has(PovTimeline.ON_GROUND);
			if (!x.meta.equals(x.a.metaAt(t0))) {
				x.meta = x.a.metaAt(t0);
				applyMeta(e, x.meta);
			}
			e.setSneaking(pose.has(PovTimeline.CROUCHING));
			e.setSprinting(pose.has(PovTimeline.SPRINTING));
			e.setInvisible(pose.has(PovTimeline.INVISIBLE));
			if (x.equipTick != t0) {
				x.equipTick = t0;
				equip(x, e, t0);
			}
			if (e instanceof LivingEntity) {
				LivingEntity l = (LivingEntity) e;
				l.headYaw = l.lastHeadYaw = pose.headYaw;
				l.bodyYaw = l.lastBodyYaw = pose.bodyYaw;
				l.attackAnimationProgress = l.lastAttackAnimationProgress = pose.attack;
				l.damagedTimer = pose.hurt;
				l.damagedTime = 10;
				float speed = x.speed[t0] + (x.speed[t1] - x.speed[t0]) * f;
				l.walkAnimationSpeed = l.lastWalkAnimationSpeed = speed;
				l.walkAnimationProgress = x.progress[t1] - x.speed[t1] * (1F - f);
				l.tilt = l.lastTilt = 0F;
			}
			if (e instanceof PlayerEntity) {
				PlayerEntity p = (PlayerEntity) e;
				float walk = x.walk[t0] + (x.walk[t1] - x.walk[t0]) * f; // between the two ticks (it ran ahead of t1 before)
				p.walkDistance = p.lastWalkDistance = walk;
				p.bob = p.lastBob = x.bob[t0] + (x.bob[t1] - x.bob[t0]) * f;
				// The cape follows the body (no physics without ticks).
				p.capeX = p.lastCapeX = pose.x;
				p.capeY = p.lastCapeY = pose.y;
				p.capeZ = p.lastCapeZ = pose.z;
				ItemStack held = p.getItemInHand();
				if (p.isUsingItem() && held != null) {
					if (p.getItemInUse() != held) {
						p.setItemInUse(held, held.getUseDuration());
					}
				} else if (p.getItemInUse() != null) {
					p.clearItemInUse();
				}
			}
			if (e == camera) {
				camera.eye = pose.eye;
			}
			if (!x.inWorld) {
				int id = nextId--;
				withPlayer(() -> world.forceEntity(id, e));
				x.inWorld = true;
			}
			rechunk(e);
		}
	}

	/** Whether the HUD pass hides food and XP (anyone but the recording player: a server never sends them). */
	private boolean hideFoodXp = true;
	/** The watched player isn't in the recording at this moment (out of tracking range, respawning): their pose is held. */
	boolean outOfView;
	private static boolean hudPass;
	private Entity hudSentinel;

	/** The recording player's hotbar, selected slot, food and XP onto the camera; for anyone else only the held item shows. */
	private void hudState(Actor x, int tick) {
		float[] hud = x.a.local ? PovTimeline.hud(x.a.item(tick, PovTimeline.HUD)) : null;
		hideFoodXp = hud == null;
		if (hud == null) {
			camera.inventory.selectedSlot = 0;
			return;
		}
		camera.inventory.selectedSlot = Math.max(0, Math.min(8, (int) hud[4]));
		for (int i = 0; i < 9; i++) {
			camera.inventory.items[i] = item(x.a.item(tick, PovTimeline.HOTBAR + i));
		}
		camera.getHungerManager().setFoodLevel((int) hud[0]);
		camera.getHungerManager().setSaturationLevel(hud[1]);
		camera.xpLevel = (int) hud[2];
		camera.xpProgress = hud[3];
	}

	/** Whether Minecraft's HUD is being drawn for the watched player now (the POV shows and exports its crosshair too). */
	public static boolean inHudPass() {
		return hudPass;
	}

	/** The HUD pass hides an opponent's food and XP now (GameGui mixin). */
	public static boolean hidesFoodXp() {
		PovSession189 s = current;
		return hudPass && s != null && s.hideFoodXp;
	}

	/** A non-living stand-in vehicle: Minecraft's status bars draw no food for a player riding one (an opponent's POV). */
	public static Entity foodHider() {
		PovSession189 s = current;
		if (s == null) {
			return null;
		}
		if (s.hudSentinel == null) {
			s.hudSentinel = new net.minecraft.entity.ItemEntity(s.world);
		}
		return s.hudSentinel;
	}

	private void equip(Actor x, Entity e, int tick) {
		if (e instanceof ItemEntity) {
			ItemStack stack = item(x.a.item(tick, PovTimeline.MAINHAND));
			if (stack != null) {
				((ItemEntity) e).setItem(stack);
			}
			return;
		}
		if (e == camera) {
			hudState(x, tick);
		}
		int[] slots = {PovTimeline.MAINHAND, PovTimeline.FEET, PovTimeline.LEGS, PovTimeline.CHEST, PovTimeline.HEAD};
		for (int i = 0; i < slots.length; i++) {
			ItemStack stack = item(x.a.item(tick, slots[i]));
			if (e instanceof PlayerEntity) {
				// A player's held item and armour (PlayerEntity.setEquipment indexes armour off by one on 1.8.9; the remote player fixes it).
				PlayerEntity p = (PlayerEntity) e;
				if (i == 0) {
					p.inventory.items[p.inventory.selectedSlot] = stack;
				} else {
					p.inventory.armor[i - 1] = stack;
				}
			} else {
				e.setEquipment(i, stack);
			}
		}
	}

	private ItemStack item(String encoded) {
		if (encoded == null || encoded.isEmpty()) {
			return null;
		}
		return items.computeIfAbsent(encoded, s -> {
			try {
				NbtCompound nbt = NbtIo.read(new DataInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(s))));
				return ItemStack.fromNbt(nbt);
			} catch (IOException | RuntimeException ex) {
				return null;
			}
		});
	}

	/** The recorded synced data (flags, skin layers, health, arrows...), as the client applies an entity data packet. */
	private static void applyMeta(Entity e, String meta) {
		for (String part : meta.split(";")) {
			if (!part.startsWith("d=")) {
				continue;
			}
			try {
				PacketByteBuf buf = new PacketByteBuf(Unpooled.wrappedBuffer(Base64.getDecoder().decode(part.substring(2))));
				List<SyncedData.Entry> entries = SyncedData.read(buf);
				if (entries != null) {
					e.getSyncedData().update(entries);
				}
			} catch (IOException | RuntimeException ex) {
				Flint.LOG.debug("Flint: POV: couldn't apply recorded entity data", ex);
			}
		}
	}

	/** Keeps a copy in the chunk section it stands in (1.8.9 draws entities chunk section by chunk section). */
	private void rechunk(Entity e) {
		int cx = MathHelper.floor(e.x / 16.0);
		int cy = Math.max(0, Math.min(15, MathHelper.floor(e.y / 16.0)));
		int cz = MathHelper.floor(e.z / 16.0);
		if (e.inChunk && e.chunkX == cx && e.chunkY == cy && e.chunkZ == cz) {
			return;
		}
		unchunk(e);
		WorldChunk chunk = world.getChunkAt(cx, cz);
		if (!chunk.isEmpty()) {
			chunk.addEntity(e);
		}
	}

	private void unchunk(Entity e) {
		if (e.inChunk) {
			WorldChunk old = world.getChunkAt(e.chunkX, e.chunkZ);
			if (!old.isEmpty()) {
				old.removeEntity(e, e.chunkY);
			}
			e.inChunk = false;
		}
	}

	// ---- drawing ----

	/**
	 * Draws the clip's world from the chosen eyes into the bound render target: the clip's world, player, camera and particle
	 * engine are Minecraft's for this call only. {@code exact} (an export) builds every outdated chunk mesh before the frame.
	 */
	void draw(boolean exact) {
		Minecraft mc = Minecraft.getInstance();
		PovWorldRendererAccess wr = (PovWorldRendererAccess) mc.worldRenderer;
		ClientWorld liveWorld = mc.world;
		LocalClientPlayerEntity livePlayer = mc.player;
		ClientPlayerInteractionManager liveInteraction = mc.interactionManager;
		Entity liveCamera = mc.getCamera();
		Entity liveTarget = mc.targetEntity;
		HitResult liveHit = mc.crosshairTarget;
		ParticleManager liveParticles = mc.particleManager;
		int livePerspective = mc.options.perspective;
		boolean liveHideGui = mc.options.hideGui;
		PovGameRendererAccess gr = (PovGameRendererAccess) mc.gameRenderer;
		float fog = gr.flint$povFogBrightness();
		float lastFog = gr.flint$povLastFogBrightness();
		float fov = gr.flint$povFov();
		float lastFov = gr.flint$povLastFov();
		PovItemInHandAccess hand = (PovItemInHandAccess) mc.getItemInHandRenderer();
		ItemStack handItem = hand.flint$povItem();
		float handHeight = hand.flint$povHeight();
		float lastHandHeight = hand.flint$povLastHeight();
		drawing = true;
		try {
			mc.world = world;
			mc.player = camera;
			mc.interactionManager = interaction;
			((com.flintclient.legacy.mixin.pov.PovMinecraftAccess) mc).flint$povSetCamera(camera);
			mc.particleManager = particles;
			mc.options.perspective = 0;
			if (wr.flint$povWorld() != world) {
				mc.worldRenderer.setWorld(world);
			}
			// The camera state Minecraft keeps between its ticks, set for this moment of the clip.
			float brightness = world.getBrightness(new BlockPos(camera.x, camera.y + camera.eye, camera.z));
			float far = mc.options.viewDistance / 32.0F;
			float fogNow = brightness * (1.0F - far) + far;
			gr.flint$povSetFogBrightness(fogNow);
			gr.flint$povSetLastFogBrightness(fogNow);
			int t = timeline.tickAt(ms);
			gr.flint$povSetFov(who.fov[t]);
			gr.flint$povSetLastFov(who.fov[t]);
			gr.flint$povLightMapDirty(true);
			hand.flint$povSetItem(camera.getItemInHand());
			hand.flint$povSetHeight(1F);
			hand.flint$povSetLastHeight(1F);
			if (!who.a.player()) {
				mc.options.hideGui = true;
			}
			mc.gameRenderer.renderWorld(1.0F, System.nanoTime() + (exact ? 0L : 4_000_000L));
			// An export frame waits for every mesh, as ReplayMod's export does (Mixin_ForceChunkLoading: set up, build, upload, again
			// until nothing is left), so no exported frame shows a half-built world.
			for (int pass = 0; exact && pass < 4 && buildMeshes(wr); pass++) {
				mc.gameRenderer.renderWorld(1.0F, System.nanoTime());
			}
			if (who.a.player() && !liveHideGui) {
				// The watched player's HUD (hotbar, hearts, armour; your own food and XP), drawn by Minecraft for the camera.
				hudPass = true;
				PlayerEntity.ChatVisibility chat = mc.options.chatVisibility;
				mc.options.chatVisibility = PlayerEntity.ChatVisibility.HIDDEN; // no live chat in a POV
				try {
					mc.gui.render(1.0F);
				} finally {
					mc.options.chatVisibility = chat;
					hudPass = false;
				}
			}
		} finally {
			drawing = false;
			mc.world = liveWorld;
			mc.player = livePlayer;
			mc.interactionManager = liveInteraction;
			((com.flintclient.legacy.mixin.pov.PovMinecraftAccess) mc).flint$povSetCamera(liveCamera);
			mc.targetEntity = liveTarget;
			mc.crosshairTarget = liveHit;
			mc.particleManager = liveParticles;
			mc.options.perspective = livePerspective;
			mc.options.hideGui = liveHideGui;
			gr.flint$povSetFogBrightness(fog);
			gr.flint$povSetLastFogBrightness(lastFog);
			gr.flint$povSetFov(fov);
			gr.flint$povSetLastFov(lastFov);
			gr.flint$povLightMapDirty(true);
			hand.flint$povSetItem(handItem);
			hand.flint$povSetHeight(handHeight);
			hand.flint$povSetLastHeight(lastHandHeight);
		}
	}

	/** Builds every outdated chunk mesh now, on this thread (as ReplayMod's export waits for all chunks). True if any was. */
	private static boolean buildMeshes(PovWorldRendererAccess wr) {
		boolean any = false;
		Iterator<RenderChunk> it = wr.flint$povDirty().iterator();
		while (it.hasNext()) {
			RenderChunk rc = it.next();
			wr.flint$povDispatcher().rebuildSync(rc);
			rc.setDirty(false);
			it.remove();
			any = true;
		}
		// The uploads waiting for this thread, without blocking: runTasks() (vanilla's stopChunkUpdates) takes back all five
		// buffers and waits forever when a worker still holds one whose upload is queued for this very thread (the 1.8.9
		// export hang when a block changed during the clip).
		net.minecraft.client.render.world.ChunkRenderDispatcher dispatcher = wr.flint$povDispatcher();
		for (int i = 0; i < 4096 && dispatcher.runTasksUntil(0L); i++) {
			// one upload per call
		}
		return any;
	}

	/** Whether the world's meshes are all built (the screen shows the POV once they are: never a half-built world). */
	boolean meshesReady() {
		Minecraft mc = Minecraft.getInstance();
		PovWorldRendererAccess wr = (PovWorldRendererAccess) mc.worldRenderer;
		return wr.flint$povWorld() == world && wr.flint$povDirty().isEmpty();
	}

	/** QA: how many blocks of a kind stand within 24 blocks of the camera, and how many logged changes are applied. */
	String count(String blockId) {
		Block block = Block.REGISTRY.get(new net.minecraft.resource.Identifier(blockId));
		int n = 0;
		int cx = MathHelper.floor(camera.x);
		int cy = MathHelper.floor(camera.y);
		int cz = MathHelper.floor(camera.z);
		for (int x = cx - 24; x <= cx + 24; x++) {
			for (int y = Math.max(0, cy - 8); y <= cy + 8; y++) {
				for (int z = cz - 24; z <= cz + 24; z++) {
					if (world.getBlockState(new BlockPos(x, y, z)).getBlock() == block) {
						n++;
					}
				}
			}
		}
		return blockId + " x" + n + " at " + Math.round(ms) + " ms (changes applied " + applied + " of " + during.size() + ")";
	}

	/** Gives the world renderer back to the live world (or none at the title screen). */
	void close() {
		if (closed) {
			return;
		}
		closed = true;
		if (current == this) {
			current = null;
			PovSound189.close();
			PovParticles189.close();
		}
		Minecraft mc = Minecraft.getInstance();
		PovWorldRendererAccess wr = (PovWorldRendererAccess) mc.worldRenderer;
		if (wr.flint$povWorld() == world) {
			mc.worldRenderer.setWorld(mc.world);
		}
		for (Actor x : actors) {
			remove(x);
		}
	}
}

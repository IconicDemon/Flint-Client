package com.flintclient.legacy.mods;

import com.flintclient.shaded.gson.JsonElement;
import com.flintclient.shaded.gson.JsonObject;
import com.flintclient.shaded.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.WeakHashMap;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.Block;
import net.minecraft.block.state.BlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.World;

/**
 * Smart entity culling for Minecraft 1.8.9, Flint's own (OptiFine / Entity Culling parity). An entity Minecraft would draw
 * but that is fully hidden behind solid blocks is skipped, which gives back frames where many entities pile up out of sight:
 * mob farms, crowded servers, towns and caves. It is the one in-world performance win 1.8.9 can't get from a mod on Ornithe
 * (Sodium's family needs LWJGL 3), done natively instead.
 *
 * <p>It never hides an entity you can see. A sight ray that reaches any corner (or the centre) of the entity through
 * non-solid blocks keeps it drawn; only an entity every one of those rays finds behind a full opaque cube is culled, and even
 * then it stays drawn for {@link #GRACE_MS} after it was last seen, so a brief occlusion never blinks it out. The block test
 * is conservative: only full opaque cubes (stone, dirt, logs) block sight, never glass, leaves, slabs, stairs, fences, water
 * or air, so a visible entity is never wrongly removed. It never culls a player (their nametags must still show through
 * walls on 1.8.9), is off in spectator and in third person (where the camera sits away from the player), and leaves anything
 * within {@link #NEAR} blocks alone.
 *
 * <p>Render thread only. One short visibility test per entity at most every {@link #RECHECK_MS} (each entity on its own phase),
 * and at most {@link #BUDGET_NANOS} of them per frame; the last answer is reused in between, so a crowd costs a bounded number
 * of block reads per frame. The config is read at start ({@link #enabled}, from {@code FlintLegacy}), never on a frame. No allocation on the hot path (a single reused {@link
 * BlockPos.Mutable}). Any error switches the whole feature off for the session rather than ever disturbing a frame.
 */
public final class Culling189 {
	private Culling189() {
	}

	/** Entities closer than this (blocks) are always drawn: the test isn't worth it, and the camera may be among them. */
	private static final double NEAR = 12.0;
	private static final double NEAR_SQ = NEAR * NEAR;
	/** How long an entity keeps being drawn after it was last seen, so a brief occlusion never blinks it out (ms). */
	private static final long GRACE_MS = 800L;
	/** The visibility test runs at most this often per entity (ms); the last answer is reused in between. */
	private static final long RECHECK_MS = 120L;
	/** The most time sight rays may take in one frame (ns); entities due past it are checked on the next frames. */
	private static final long BUDGET_NANOS = 300_000L;
	/** The frame ({@code HudTiming.frame}) the budget is counted for, and the ray time spent in it (render thread). */
	private static long budgetFrame = -1;
	private static long budgetUsed;
	/** Fallback eye height above the view position, used only when the view entity's own eye height can't be read (normally
	 *  the real {@code getEyeHeight()} is used): a standing player's eye. */
	private static final double EYE = 1.62;
	/** The furthest a sight ray is traced (blocks); past this the entity is treated as visible (never wrongly culled). */
	private static final int MAX_STEPS = 256;

	/** Set on the first error: the feature stays off for the rest of the session. */
	private static volatile boolean faulted;

	/** The Flint Performance Core module id for this feature, so {@code flint-performance.json}'s {@code modules} can force it
	 *  on or off (an explicit override wins over Automatic Optimization). */
	private static final String MODULE_ID = "entityCulling189";
	/** Whether culling runs this launch (Automatic Optimization, unless the config overrides it): read once, then cached. */
	private static volatile Boolean enabled;

	/**
	 * Whether smart entity culling is on for this launch. It follows the launcher's one performance switch, Automatic
	 * Optimization (on by default), and {@code flint-performance.json}'s {@code modules.entityCulling189} override wins over
	 * it. Read once from the config the launcher wrote, then cached; a missing or unreadable file means on, the default.
	 */
	public static boolean enabled() {
		Boolean e = enabled;
		if (e == null) {
			e = readEnabled();
			enabled = e;
		}
		return e;
	}

	private static boolean readEnabled() {
		try {
			Path file = FabricLoader.getInstance().getConfigDir().resolve("flint-performance.json");
			if (!Files.isRegularFile(file)) {
				return true;
			}
			JsonElement root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
			if (!root.isJsonObject()) {
				return true;
			}
			JsonObject obj = root.getAsJsonObject();
			Boolean override = readBool(obj.has("modules") && obj.get("modules").isJsonObject() ? obj.getAsJsonObject("modules") : null, MODULE_ID);
			if (override != null) {
				return override;
			}
			Boolean auto = readBool(obj, "automaticOptimization");
			return auto == null || auto;
		} catch (RuntimeException | IOException e) {
			return true;
		}
	}

	/** The boolean value of {@code key} in {@code obj}, or null when it's absent, not a boolean, or {@code obj} is null. */
	private static Boolean readBool(JsonObject obj, String key) {
		if (obj == null || !obj.has(key) || !obj.get(key).isJsonPrimitive() || !obj.getAsJsonPrimitive(key).isBoolean()) {
			return null;
		}
		return obj.get(key).getAsBoolean();
	}

	/** Per-entity state on the render thread: {@code [lastCheckMs, visibleUntilMs]}. Weak keys: an entry goes when the
	 *  entity does. Touched only from the render thread (one world's entities, drawn one after another). */
	private static final WeakHashMap<Entity, long[]> STATE = new WeakHashMap<>();

	/** One reused block position for the ray walk (render thread only), so the test allocates nothing per frame. */
	private static final BlockPos.Mutable SCRATCH = new BlockPos.Mutable(0, 0, 0);

	/**
	 * Whether {@code entity} (one Minecraft would otherwise draw) is fully hidden behind solid blocks and may be skipped.
	 * {@code camX/camY/camZ} is the view position Minecraft passes to {@code EntityRenderDispatcher.shouldRender}.
	 */
	public static boolean occluded(Entity entity, double camX, double camY, double camZ) {
		if (faulted || entity == null) {
			return false;
		}
		Minecraft mc = Minecraft.getInstance();
		if (mc == null) {
			return false;
		}
		World world = mc.world;
		if (world == null) {
			return false;
		}
		// Never cull a player. On 1.8.9 player nametags render through walls by default (PvP), so culling an occluded player
		// would hide their nametag -- a regression. Players are occlusion-exempt, exactly as vanilla draws them.
		if (entity == mc.player || entity instanceof PlayerEntity) {
			return false;
		}
		// Skip in spectator (the camera noclips and can sit inside terrain, which would occlude everything) and outside
		// first person (there the real camera sits away from the player, so a ray from the player could hide what it sees).
		if (mc.player == null || mc.player.isSpectator()) {
			return false;
		}
		if (mc.options == null || mc.options.perspective != 0) {
			return false;
		}
		Box box = entity.getShape();
		if (box == null) {
			return false;
		}

		// Rays start from the eye of the actual view entity (the player, or whatever the camera follows), not a fixed height,
		// so a low wall the feet sit behind but the eye sees over never hides what you can see.
		Entity view = mc.getEntityRenderDispatcher() == null ? null : mc.getEntityRenderDispatcher().camera;
		double ox = camX;
		double oy = camY + (view != null ? view.getEyeHeight() : EYE);
		double oz = camZ;
		double cx = (box.minX + box.maxX) * 0.5;
		double cy = (box.minY + box.maxY) * 0.5;
		double cz = (box.minZ + box.maxZ) * 0.5;
		double dx = cx - ox;
		double dy = cy - oy;
		double dz = cz - oz;
		if (dx * dx + dy * dy + dz * dz <= NEAR_SQ) {
			return false;
		}

		long now = System.currentTimeMillis();
		long[] st = STATE.get(entity);
		if (st == null) {
			// Never checked (lastCheck 0): checked as soon as this frame's budget allows, drawn until then.
			st = new long[] { 0L, 0L };
			STATE.put(entity, st);
		}
		// Reuse the recent answer: between checks, drawn while still inside the grace window.
		if (st[0] != 0 && now - st[0] >= 0 && now - st[0] < RECHECK_MS) {
			return now >= st[1];
		}
		// A bounded amount of ray work per frame: a crowd's checks spread over the next frames instead of one long frame.
		long frame = com.flintclient.legacy.HudTiming.frame;
		if (frame != budgetFrame) {
			budgetFrame = frame;
			budgetUsed = 0;
		}
		if (budgetUsed >= BUDGET_NANOS) {
			// Out of budget: checked on a later frame. Until then drawn when never checked or overdue by more than the grace
			// (never wrongly hidden), otherwise the last answer stands, as between checks.
			return st[0] != 0 && now - st[0] < RECHECK_MS + GRACE_MS && now >= st[1];
		}
		boolean firstCheck = st[0] == 0;
		// The next check comes RECHECK_MS after this one; an entity's first check is set back by its own offset, so a crowd that
		// came into view together rechecks spread over the interval, not all in one frame.
		st[0] = firstCheck ? now - (System.identityHashCode(entity) & 0x7fffffff) % RECHECK_MS : now;
		long t0 = System.nanoTime();
		boolean visible = visibleToAnyCorner(world, ox, oy, oz, box);
		budgetUsed += System.nanoTime() - t0;
		if (visible) {
			st[1] = now + GRACE_MS; // keep drawing for a moment after it was last in sight
			return false;
		}
		return now >= st[1]; // occluded now; cull only once the grace since it was last seen has passed
	}

	/** Whether a sight ray from the eye reaches the centre or any corner of the box without crossing a full opaque cube. */
	private static boolean visibleToAnyCorner(World world, double ox, double oy, double oz, Box box) {
		double inset = 0.1; // a point exactly on a block face shouldn't read as inside that block
		double x0 = box.minX + inset;
		double x1 = box.maxX - inset;
		double y0 = box.minY + inset;
		double y1 = box.maxY - inset;
		double z0 = box.minZ + inset;
		double z1 = box.maxZ - inset;
		// Centre first: the common hit, so the usual case is one ray.
		if (clearRay(world, ox, oy, oz, (x0 + x1) * 0.5, (y0 + y1) * 0.5, (z0 + z1) * 0.5)) {
			return true;
		}
		for (int i = 0; i < 8; i++) {
			double px = (i & 1) == 0 ? x0 : x1;
			double py = (i & 2) == 0 ? y0 : y1;
			double pz = (i & 4) == 0 ? z0 : z1;
			if (clearRay(world, ox, oy, oz, px, py, pz)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether the straight line from the eye to {@code (tx,ty,tz)} crosses no full opaque cube. Sampled about every half
	 * block; a sample can only miss a block (never invent one), so the worst case is drawing an entity that could have been
	 * culled, never hiding one that should be drawn.
	 */
	private static boolean clearRay(World world, double ox, double oy, double oz, double tx, double ty, double tz) {
		double dx = tx - ox;
		double dy = ty - oy;
		double dz = tz - oz;
		double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (dist < 1.0e-4) {
			return true;
		}
		int steps = (int) Math.min(MAX_STEPS, Math.ceil(dist * 2.0));
		double inv = 1.0 / steps;
		int lastX = Integer.MIN_VALUE;
		int lastY = Integer.MIN_VALUE;
		int lastZ = Integer.MIN_VALUE;
		// Skip the eye's own block (i=0) and the entity's block (i=steps): neither occludes the entity.
		for (int i = 1; i < steps; i++) {
			double t = i * inv;
			int bx = floor(ox + dx * t);
			int by = floor(oy + dy * t);
			int bz = floor(oz + dz * t);
			if (bx == lastX && by == lastY && bz == lastZ) {
				continue;
			}
			lastX = bx;
			lastY = by;
			lastZ = bz;
			if (blocksSight(world, bx, by, bz)) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Whether the block here is a full opaque cube that blocks sight (stone, dirt, logs; not glass, leaves, slabs, stairs,
	 * fences, water or air). Conservative: anything uncertain counts as see-through, so a visible entity is never culled.
	 */
	private static boolean blocksSight(World world, int x, int y, int z) {
		BlockState state = world.getBlockState(SCRATCH.set(x, y, z));
		if (state == null) {
			return false;
		}
		Block block = state.getBlock();
		return block != null && block.isOpaque();
	}

	private static int floor(double v) {
		int i = (int) v;
		return v < i ? i - 1 : i;
	}

	/** On any error the feature switches off for the rest of the session rather than ever disturbing a frame. */
	public static void fault(Throwable e) {
		if (!faulted) {
			faulted = true;
			org.apache.logging.log4j.LogManager.getLogger("Flint").warn("Flint smart entity culling hit an error; it's off for this session", e);
		}
	}
}

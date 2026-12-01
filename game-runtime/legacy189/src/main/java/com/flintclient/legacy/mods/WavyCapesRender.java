package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.CapeCloth;
import com.flintclient.client.control.feature.CapeSim;
import com.flintclient.client.control.model.mods.VisualMods;
import com.flintclient.legacy.Flint;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.MathHelper;
import org.jspecify.annotations.Nullable;
import org.lwjgl.opengl.GL11;

/**
 * Minecraft 1.8.9's side of Wavy Capes, 26.3's {@code Mc263Capes} on 1.8.9's cape layer: right where Minecraft would lean its
 * cape box and draw it, Flint's cloth is drawn instead, textured exactly as the cape box (64 by 32), smooth or in blocky steps.
 * <ul>
 * <li>Realistic (the default): {@link CapeCloth}, stepped 60 times a second on the frame clock and drawn between its last two
 * steps. It reads the wearer's motion as it is drawn: forward, up and down, sideways and the body's turn; crouching, underwater.</li>
 * <li>Simulation, Simulation 3D and Dungeons: {@link CapeSim}, moved every game tick, drawn between the last two ticks.</li>
 * <li>Vanilla: Minecraft's own cape; with waves on, Minecraft's lean drawn here so the waves can ripple down it.</li>
 * </ul>
 * 1.8.9's cape hangs from a point behind the shoulders, not from the body, and leans 25 degrees more as you crouch: Realistic's
 * crouching angle is its own here (no body lean to take off). A change of movement crossfades, waves ease in and out. Capes in
 * menu pictures stay Minecraft's. Render thread; no allocation per frame once a cape is known.
 */
public final class WavyCapesRender {
	/** A cape not drawn for this many ticks is forgotten. */
	private static final int IDLE = 100;
	private static final int MOST_CAPES = 256;
	private static final int ROWS = CapeSim.SEGMENTS;
	private static final int POINTS = ROWS + 1;
	private static final int SETTLE_STEPS = 45;
	private static final double TELEPORT = 10;
	private static final float BLEND_SECONDS = 0.3F;
	private static final float WAVE_SECONDS = 0.4F;
	/** 1.8.9's crouch: the cape leans this much more (degrees), the body's pitch is half a radian. */
	private static final float CROUCH_LEAN = 28.647888F;

	private static final Cape[] CAPES = new Cape[MOST_CAPES];
	private static int count;
	private static final CapeCloth.Motion MOTION = new CapeCloth.Motion();
	private static final int EDGES = 0;
	private static final int MIDDLE = 1;
	private static final float[] LINE = new float[2 * POINTS * 3];
	private static final int COLUMNS = 4;
	private static final float[] COLUMN_X = {-5, -5F / 3, 5F / 3, 5};
	private static final int[] COLUMN_CHAIN = {EDGES, MIDDLE, MIDDLE, EDGES};
	private static final float[] ACROSS = new float[POINTS * 3];
	private static final float[] CENTRE = new float[COLUMNS * POINTS * 3];
	private static final float[] OUTER = new float[COLUMNS * POINTS * 3];
	private static final float[] INNER = new float[COLUMNS * POINTS * 3];
	private static final float[] PX = new float[POINTS];
	private static final float[] PY = new float[POINTS];
	private static final float[] PZ = new float[POINTS];
	private static final float[][] CORNERS = new float[POINTS * 2][12];
	private static float nx;
	private static float ny;
	private static float nz;
	private static @Nullable BufferBuilder buffer;
	/** Your cape's tip as last drawn (QA): x, y, z in the cape's pixels, and how many draws. */
	private static final float[] DEV_TIP = new float[3];
	private static int devDraws;

	private WavyCapesRender() {
	}

	/** One player's cape. */
	private static final class Cape {
		int id;
		@Nullable CapeSim sim;
		@Nullable CapeCloth cloth;
		int idle;
		int movement = -1;
		long seen;
		float blend = 1;
		float waves;
		boolean drawn;
		final float[] last = new float[LINE.length];
		final float[] from = new float[LINE.length];
		float partial;
		float back;
		boolean blocky;
		boolean underwater;
		boolean mine;
		float lean;
		float lean2;
	}

	private static @Nullable WavyCapes module() {
		return Flint.ready() ? Flint.modules().wavyCapes : null;
	}

	private static boolean wavey(int movement) {
		return movement == VisualMods.WavyCapes.SIMULATION || movement == VisualMods.WavyCapes.SIMULATION_3D
			|| movement == VisualMods.WavyCapes.DUNGEONS;
	}

	private static int kind(int movement) {
		switch (movement) {
			case VisualMods.WavyCapes.SIMULATION:
				return CapeSim.FLAT;
			case VisualMods.WavyCapes.DUNGEONS:
				return CapeSim.DUNGEONS;
			default:
				return CapeSim.THREE_D;
		}
	}

	/** Forgets every cape (switched off, a new world). */
	public static void clear() {
		for (int i = 0; i < count; i++) {
			CAPES[i] = null;
		}
		count = 0;
	}

	private static @Nullable Cape find(int id) {
		for (int i = 0; i < count; i++) {
			if (CAPES[i].id == id) {
				return CAPES[i];
			}
		}
		return null;
	}

	private static void remove(int i) {
		CAPES[i] = CAPES[--count];
		CAPES[count] = null;
	}

	/** Every client tick while on: Wavey Capes' cloths move one tick; capes not drawn for a while are dropped. */
	static void tick(WavyCapes mod) {
		if (count == 0) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		if (mc.world == null) {
			clear();
			return;
		}
		int movement = mod.movement.index();
		boolean paused = mc.isPaused();
		for (int i = count - 1; i >= 0; i--) {
			Cape cape = CAPES[i];
			Entity entity = mc.world.getEntity(cape.id);
			if (++cape.idle > IDLE || !(entity instanceof ClientPlayerEntity)) {
				remove(i);
				continue;
			}
			CapeSim sim = cape.sim;
			if (sim != null && !paused && wavey(movement) && sim.kind() == kind(movement)) {
				step(sim, (ClientPlayerEntity) entity, mod);
			}
		}
	}

	private static boolean underwater(Entity e) {
		return e.isSubmergedIn(Material.WATER);
	}

	private static void ensureSim(Cape cape, ClientPlayerEntity player, WavyCapes mod, int movement) {
		int kind = kind(movement);
		if (cape.sim != null && cape.sim.kind() == kind) {
			return;
		}
		CapeSim sim = new CapeSim(kind);
		sim.step(1, 1, 0, false, settings(mod, player));
		for (int i = 0; i < 5; i++) {
			step(sim, player, mod);
		}
		cape.sim = sim;
	}

	private static CapeSim.Settings settings(WavyCapes mod, ClientPlayerEntity player) {
		float gravity = mod.gravity.value() / (underwater(player) ? 10F : 1F);
		float gx = 0;
		float gy = -1;
		if (mod.gravityVector.on()) {
			double r = Math.toRadians(player.isSneaking() ? CROUCH_LEAN : 0);
			gx = (float) Math.sin(r);
			gy = (float) -Math.cos(r);
		}
		return new CapeSim.Settings(gravity, -gx, -gy, 0);
	}

	/** One tick of Wavey Capes' motion for {@code player}'s cape (as 26.3 reads it). */
	private static void step(CapeSim sim, ClientPlayerEntity player, WavyCapes mod) {
		double d = player.capeX - player.x;
		double m = player.capeZ - player.z;
		float bodyYaw = player.bodyYaw;
		double o = Math.sin(Math.toRadians(bodyYaw));
		double p = -Math.cos(Math.toRadians(bodyYaw));
		float height = mod.height.value();
		if (underwater(player)) {
			height *= 2;
		}
		double fall = Math.max(0, Math.min(1, (player.lastY - player.y) * 10));
		float yaw = (float) Math.toRadians(-player.yaw);
		float strave = (float) (Math.cos(yaw) * (player.x - player.lastX) - Math.sin(yaw) * (player.z - player.lastZ));
		double back = d * o + m * p + fall;
		double up = (player.y - player.lastY) * height;
		double left = -strave * mod.sideways.value();
		sim.step((float) back, (float) up, (float) left, player.isSneaking(), settings(mod, player));
	}

	/** What moves Realistic's cloth this frame: {@code player}'s motion over its last tick, in its body's frame. */
	private static CapeCloth.Motion motion(ClientPlayerEntity player, WavyCapes mod) {
		CapeCloth.Motion m = MOTION.still();
		m.gravity = mod.gravity.value() / 25F;
		m.height = mod.height.value() / 6F;
		m.sideways = mod.sideways.value() / 2F;
		double dx = player.x - player.lastX;
		double dy = player.y - player.lastY;
		double dz = player.z - player.lastZ;
		if (Math.abs(dx) > TELEPORT || Math.abs(dy) > TELEPORT || Math.abs(dz) > TELEPORT) {
			dx = dy = dz = 0;
		}
		double yaw = Math.toRadians(player.bodyYaw);
		double forwardX = -Math.sin(yaw);
		double forwardZ = Math.cos(yaw);
		m.forward = (float) (dx * forwardX + dz * forwardZ);
		m.right = (float) (-dx * forwardZ + dz * forwardX);
		m.up = (float) dy;
		float turn = (player.bodyYaw - player.lastBodyYaw) % 360;
		m.turn = turn > 180 ? turn - 360 : turn < -180 ? turn + 360 : turn;
		m.pitch = player.pitch;
		m.underwater = underwater(player);
		if (player.isSneaking()) {
			// 1.8.9's cape hangs from behind the shoulders, not from the leaning body: the whole crouching angle is its own.
			m.angle = CapeCloth.CROUCH;
		}
		return m;
	}

	/**
	 * From the cape layer, in place of Minecraft's lean and box (the layer's own checks passed, its texture bound and its matrix
	 * pushed and moved behind the shoulders): whether Flint drew the cape. False leaves it to Minecraft.
	 */
	public static boolean draw(ClientPlayerEntity player, ModelPart part, float tickDelta) {
		WavyCapes mod = module();
		if (mod == null || !mod.enabled() || Skins3dRender.inGuiPicture()) {
			return false;
		}
		try {
			return drawCape(mod, player, part, tickDelta);
		} catch (RuntimeException | LinkageError e) {
			clear();
			Flint.fault(mod, e);
			return false;
		}
	}

	private static boolean drawCape(WavyCapes mod, ClientPlayerEntity player, ModelPart part, float tickDelta) {
		Minecraft mc = Minecraft.getInstance();
		boolean mine = player == mc.player;
		if (!mine && !mod.others.on()) {
			return false;
		}
		int movement = mod.movement.index();
		boolean waves = mod.windMode.index() == 1;
		int id = player.getNetworkId();
		Cape cape = find(id);
		if (cape == null) {
			if (count == MOST_CAPES) {
				return false;
			}
			cape = new Cape();
			cape.id = id;
			CAPES[count++] = cape;
		}
		cape.idle = 0;
		long now = System.nanoTime();
		float dt = cape.seen == 0 ? 0 : Math.min(0.25F, Math.max(0, (now - cape.seen) / 1e9F));
		cape.seen = now;
		cape.partial = tickDelta;
		Entity camera = mc.getCamera();
		double distanceSq = 0;
		if (camera != null) {
			double ex = player.x - camera.x;
			double ey = player.y - camera.y;
			double ez = player.z - camera.z;
			distanceSq = ex * ex + ey * ey + ez * ez;
		}
		cape.back = Skins3dRender.jacketDepth(player, distanceSq);
		cape.blocky = mod.style.index() == 1;
		cape.underwater = underwater(player);
		cape.mine = mine;
		vanillaLean(cape, player, tickDelta);
		if (movement != cape.movement) {
			if (cape.movement >= 0) {
				if (!cape.drawn) {
					vanillaLine(cape, 0);
					System.arraycopy(LINE, 0, cape.last, 0, LINE.length);
				}
				System.arraycopy(cape.last, 0, cape.from, 0, LINE.length);
				cape.blend = 0;
			}
			cape.movement = movement;
		}
		cape.blend = Math.min(1, cape.blend + dt / BLEND_SECONDS);
		cape.waves = waves ? Math.min(1, cape.waves + dt / WAVE_SECONDS) : Math.max(0, cape.waves - dt / WAVE_SECONDS);
		if (movement != VisualMods.WavyCapes.REALISTIC) {
			cape.cloth = null;
		}
		if (!wavey(movement)) {
			cape.sim = null;
		}
		if (movement == VisualMods.WavyCapes.VANILLA && cape.waves <= 0 && cape.blend >= 1) {
			cape.drawn = false;
			return false;
		}
		if (movement == VisualMods.WavyCapes.REALISTIC) {
			CapeCloth.Motion motion = motion(player, mod);
			CapeCloth cloth = cape.cloth;
			if (cloth == null) {
				cloth = new CapeCloth();
				cloth.settle(motion, SETTLE_STEPS);
				cloth.advance(now, motion);
				cape.cloth = cloth;
			} else if (mc.isPaused()) {
				cloth.hold(now);
			} else {
				cloth.advance(now, motion);
			}
		} else if (wavey(movement)) {
			ensureSim(cape, player, mod, movement);
		}
		// Hung as Minecraft hangs its box: turned to face back, from the part's pivot (lower while crouching).
		GlStateManager.rotatef(180, 0, 1, 0);
		GlStateManager.translatef(part.x / 16F, part.y / 16F, part.z / 16F);
		render(cape);
		return true;
	}

	/** Minecraft 1.8.9's own lean of {@code player}'s cape (its cape layer's sums): the forward and the sideways one. */
	private static void vanillaLean(Cape cape, ClientPlayerEntity player, float t) {
		double dx = player.lastCapeX + (player.capeX - player.lastCapeX) * t - (player.lastX + (player.x - player.lastX) * t);
		double dy = player.lastCapeY + (player.capeY - player.lastCapeY) * t - (player.lastY + (player.y - player.lastY) * t);
		double dz = player.lastCapeZ + (player.capeZ - player.lastCapeZ) * t - (player.lastZ + (player.z - player.lastZ) * t);
		float body = player.lastBodyYaw + (player.bodyYaw - player.lastBodyYaw) * t;
		double s = MathHelper.sin(body * (float) Math.PI / 180F);
		double c = -MathHelper.cos(body * (float) Math.PI / 180F);
		float rise = MathHelper.clamp((float) dy * 10, -6, 32);
		float forward = (float) (dx * s + dz * c) * 100;
		float side = (float) (dx * c - dz * s) * 100;
		if (forward < 0) {
			forward = 0;
		}
		float bob = player.lastBob + (player.bob - player.lastBob) * t;
		rise += MathHelper.sin((player.lastWalkDistance + (player.walkDistance - player.lastWalkDistance) * t) * 6) * 32 * bob;
		if (player.isSneaking()) {
			rise += 25;
		}
		cape.lean = 6 + forward / 2 + rise;
		cape.lean2 = side / 2;
	}

	/** Your cape's tip as last drawn, for QA: its x, y, z in the cape's pixels and the draw count. */
	public static String yourTip() {
		return String.format(java.util.Locale.ROOT, "tip %.2f %.2f %.2f draws=%d capes=%d", DEV_TIP[0], DEV_TIP[1], DEV_TIP[2], devDraws, count);
	}

	/** How many capes are being followed (QA). */
	public static int followed() {
		return count;
	}

	private static float wave(int part, boolean underwater, long now) {
		long period = underwater ? 3_240_000_000L : 1_080_000_000L;
		double phase = Math.floorMod(now, period) * 360.0 / period;
		float along = (part + 1) / 16.0F;
		return (float) (Math.sin(Math.toRadians(along * 360.0F - phase)) * 3.0);
	}

	private static float ease(float t) {
		return t * t * (3 - 2 * t);
	}

	/** Point {@code i} of chain {@code chain} into {@link #LINE}, in the cape part's space (as on 26.3). */
	private static void put(int chain, int i, float side, float down, float away, float tilt, float sideTilt, float back) {
		double tr = Math.toRadians(tilt);
		float c = (float) Math.cos(tr);
		float s = (float) Math.sin(tr);
		int k = (chain * POINTS + i) * 3;
		LINE[k] = side + down * sideTilt;
		LINE[k + 1] = down * c - away * s;
		LINE[k + 2] = -(down * s + away * c) - 0.5F - back;
	}

	private static void vanillaLine(Cape cape, float waves) {
		float sideTilt = (float) Math.sin(Math.toRadians(cape.lean2));
		for (int i = 0; i < POINTS; i++) {
			float tilt = cape.lean + (waves > 0 ? waves * wave(Math.min(i, ROWS - 1), cape.underwater, cape.seen) : 0);
			put(MIDDLE, i, 0, i, 0, tilt, sideTilt, cape.back);
		}
		System.arraycopy(LINE, MIDDLE * POINTS * 3, LINE, EDGES * POINTS * 3, POINTS * 3);
	}

	private static void line(Cape cape) {
		float waves = ease(cape.waves);
		CapeCloth cloth = cape.cloth;
		CapeSim sim = cape.sim;
		if (cloth != null) {
			float a = cloth.alpha();
			for (int chain = 0; chain < 2; chain++) {
				int c = chain == EDGES ? CapeCloth.EDGE : CapeCloth.MIDDLE;
				for (int i = 0; i < POINTS; i++) {
					float tilt = waves > 0 ? waves * wave(Math.min(i, ROWS - 1), cape.underwater, cape.seen) : 0;
					put(chain, i, cloth.side(c, i, a), cloth.down(c, i, a), cloth.away(c, i, a), tilt, 0, cape.back);
				}
			}
			return;
		}
		if (sim != null) {
			float t = cape.partial;
			for (int part = 0; part < ROWS; part++) {
				float side = sim.side(part, t);
				float down = sim.down(part, t);
				float away = sim.away(part, t);
				float tilt = 6 + (waves > 0 ? waves * wave(part, cape.underwater, cape.seen) : 0);
				put(MIDDLE, part, side, down, away, tilt, 0, cape.back);
				if (part == ROWS - 1) {
					double th = Math.toRadians(sim.linkAngle(part, t));
					put(MIDDLE, ROWS, side, down + (float) Math.cos(th), away + (float) Math.sin(th), tilt, 0, cape.back);
				}
			}
			System.arraycopy(LINE, MIDDLE * POINTS * 3, LINE, EDGES * POINTS * 3, POINTS * 3);
			return;
		}
		vanillaLine(cape, waves);
	}

	private static void render(Cape cape) {
		line(cape);
		if (cape.blend < 1) {
			float k = ease(cape.blend);
			float[] from = cape.from;
			for (int i = 0; i < LINE.length; i++) {
				LINE[i] = from[i] + (LINE[i] - from[i]) * k;
			}
		}
		System.arraycopy(LINE, 0, cape.last, 0, LINE.length);
		cape.drawn = true;
		if (cape.mine) {
			System.arraycopy(LINE, (MIDDLE * POINTS + ROWS) * 3, DEV_TIP, 0, 3);
			devDraws++;
		}
		BufferBuilder b = Tesselator.getInstance().getBuffer();
		buffer = b;
		b.begin(GL11.GL_QUADS, DefaultVertexFormat.POSITION_TEX_NORMAL);
		if (cape.blocky) {
			for (int i = 0; i < POINTS; i++) {
				int k = (MIDDLE * POINTS + i) * 3;
				PX[i] = LINE[k];
				PY[i] = LINE[k + 1];
				PZ[i] = LINE[k + 2];
			}
			for (int k = 0; k < ROWS; k++) {
				frame(k, k + 1, k, 2 * k);
				frame(k, k + 1, k + 1, 2 * k + 1);
				row(2 * k, 2 * k + 1, k, true, true);
			}
		} else {
			smooth();
		}
		Tesselator.getInstance().end();
		buffer = null;
	}

	private static void smooth() {
		int middle = MIDDLE * POINTS * 3;
		for (int r = 0; r < POINTS; r++) {
			int from = middle + Math.max(0, r - 1) * 3;
			int to = middle + Math.min(ROWS, r + 1) * 3;
			float tx = LINE[to] - LINE[from];
			float ty = LINE[to + 1] - LINE[from + 1];
			float tz = LINE[to + 2] - LINE[from + 2];
			float tl = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
			if (tl < 1e-5F) {
				tx = 0;
				ty = 1;
				tz = 0;
			} else {
				tx /= tl;
				ty /= tl;
				tz /= tl;
			}
			float ax = 1 - tx * tx;
			float ay = -tx * ty;
			float az = -tx * tz;
			float al = (float) Math.sqrt(ax * ax + ay * ay + az * az);
			if (al < 1e-5F) {
				ax = 1;
				ay = 0;
				az = 0;
			} else {
				ax /= al;
				ay /= al;
				az /= al;
			}
			ACROSS[r * 3] = ax;
			ACROSS[r * 3 + 1] = ay;
			ACROSS[r * 3 + 2] = az;
		}
		for (int c = 0; c < COLUMNS; c++) {
			for (int r = 0; r < POINTS; r++) {
				int src = (COLUMN_CHAIN[c] * POINTS + r) * 3;
				int dst = (c * POINTS + r) * 3;
				for (int j = 0; j < 3; j++) {
					CENTRE[dst + j] = LINE[src + j] + ACROSS[r * 3 + j] * COLUMN_X[c];
				}
			}
		}
		for (int c = 0; c < COLUMNS; c++) {
			for (int r = 0; r < POINTS; r++) {
				int at = (c * POINTS + r) * 3;
				int down = (c * POINTS + Math.min(ROWS, r + 1)) * 3;
				int up = (c * POINTS + Math.max(0, r - 1)) * 3;
				int right = (Math.min(COLUMNS - 1, c + 1) * POINTS + r) * 3;
				int left = (Math.max(0, c - 1) * POINTS + r) * 3;
				float vx = CENTRE[down] - CENTRE[up];
				float vy = CENTRE[down + 1] - CENTRE[up + 1];
				float vz = CENTRE[down + 2] - CENTRE[up + 2];
				float hx = CENTRE[right] - CENTRE[left];
				float hy = CENTRE[right + 1] - CENTRE[left + 1];
				float hz = CENTRE[right + 2] - CENTRE[left + 2];
				float qx = hy * vz - hz * vy;
				float qy = hz * vx - hx * vz;
				float qz = hx * vy - hy * vx;
				float ql = (float) Math.sqrt(qx * qx + qy * qy + qz * qz);
				if (ql < 1e-5F) {
					qx = 0;
					qy = 0;
					qz = 1;
				} else {
					qx /= ql;
					qy /= ql;
					qz /= ql;
				}
				for (int j = 0; j < 3; j++) {
					float n = j == 0 ? qx : j == 1 ? qy : qz;
					OUTER[at + j] = CENTRE[at + j] - n * 0.5F;
					INNER[at + j] = CENTRE[at + j] + n * 0.5F;
				}
			}
		}
		for (int k = 0; k < ROWS; k++) {
			float v0 = (1 + k) / 32F;
			float v1 = (2 + k) / 32F;
			for (int s = 0; s < COLUMNS - 1; s++) {
				int l0 = (s * POINTS + k) * 3;
				int l1 = l0 + 3;
				int r0 = ((s + 1) * POINTS + k) * 3;
				int r1 = r0 + 3;
				float xl = COLUMN_X[s];
				float xr = COLUMN_X[s + 1];
				quad(OUTER, r0, OUTER, l0, OUTER, l1, OUTER, r1, (6 + xr) / 64, v0, (6 + xl) / 64, v0, (6 + xl) / 64, v1, (6 + xr) / 64, v1);
				quad(INNER, l0, INNER, r0, INNER, r1, INNER, l1, (17 - xl) / 64, v0, (17 - xr) / 64, v0, (17 - xr) / 64, v1, (17 - xl) / 64, v1);
			}
			int l0 = k * 3;
			int l1 = l0 + 3;
			int r0 = ((COLUMNS - 1) * POINTS + k) * 3;
			int r1 = r0 + 3;
			quad(OUTER, l0, INNER, l0, INNER, l1, OUTER, l1, 1 / 64F, v0, 0, v0, 0, v1, 1 / 64F, v1);
			quad(INNER, r0, OUTER, r0, OUTER, r1, INNER, r1, 12 / 64F, v0, 11 / 64F, v0, 11 / 64F, v1, 12 / 64F, v1);
		}
		for (int s = 0; s < COLUMNS - 1; s++) {
			float xl = COLUMN_X[s];
			float xr = COLUMN_X[s + 1];
			int lt = (s * POINTS) * 3;
			int rt = ((s + 1) * POINTS) * 3;
			int lb = lt + ROWS * 3;
			int rb = rt + ROWS * 3;
			quad(INNER, rt, INNER, lt, OUTER, lt, OUTER, rt, (6 + xr) / 64, 0, (6 + xl) / 64, 0, (6 + xl) / 64, 1 / 32F, (6 + xr) / 64, 1 / 32F);
			quad(OUTER, rb, OUTER, lb, INNER, lb, INNER, rb, (16 + xr) / 64, 1 / 32F, (16 + xl) / 64, 1 / 32F, (16 + xl) / 64, 0, (16 + xr) / 64,
				0);
		}
	}

	private static void frame(int from, int to, int at, int slot) {
		float tx = PX[to] - PX[from];
		float ty = PY[to] - PY[from];
		float tz = PZ[to] - PZ[from];
		float tl = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
		if (tl < 1e-5F) {
			tx = 0;
			ty = 1;
			tz = 0;
		} else {
			tx /= tl;
			ty /= tl;
			tz /= tl;
		}
		float ax = 1 - tx * tx;
		float ay = -tx * ty;
		float az = -tx * tz;
		float al = (float) Math.sqrt(ax * ax + ay * ay + az * az);
		if (al < 1e-5F) {
			ax = 1;
			ay = 0;
			az = 0;
		} else {
			ax /= al;
			ay /= al;
			az /= al;
		}
		float qx = ay * tz - az * ty;
		float qy = az * tx - ax * tz;
		float qz = ax * ty - ay * tx;
		float[] c = CORNERS[slot];
		for (int k = 0; k < 4; k++) {
			float side = (k & 1) == 0 ? -5 : 5;
			float depth = k < 2 ? -0.5F : 0.5F;
			c[k * 3] = PX[at] + ax * side + qx * depth;
			c[k * 3 + 1] = PY[at] + ay * side + qy * depth;
			c[k * 3 + 2] = PZ[at] + az * side + qz * depth;
		}
	}

	private static void row(int top, int bottom, int row, boolean cap, boolean foot) {
		float[] tp = CORNERS[top];
		float[] bt = CORNERS[bottom];
		float v0 = (1 + row) / 32F;
		float v1 = (2 + row) / 32F;
		quad(tp, 3, tp, 0, bt, 0, bt, 3, 11 / 64F, v0, 1 / 64F, v0, 1 / 64F, v1, 11 / 64F, v1);
		quad(tp, 6, tp, 9, bt, 9, bt, 6, 22 / 64F, v0, 12 / 64F, v0, 12 / 64F, v1, 22 / 64F, v1);
		quad(tp, 0, tp, 6, bt, 6, bt, 0, 1 / 64F, v0, 0, v0, 0, v1, 1 / 64F, v1);
		quad(tp, 9, tp, 3, bt, 3, bt, 9, 12 / 64F, v0, 11 / 64F, v0, 11 / 64F, v1, 12 / 64F, v1);
		if (cap) {
			float tv0 = top == 0 ? 0 : v0 + 0.5F / 32;
			float tv1 = top == 0 ? 1 / 32F : v0 + 0.5F / 32;
			quad(tp, 9, tp, 6, tp, 0, tp, 3, 11 / 64F, tv0, 1 / 64F, tv0, 1 / 64F, tv1, 11 / 64F, tv1);
		}
		if (foot) {
			boolean last = row == ROWS - 1;
			float uA = last ? 21 / 64F : 11 / 64F;
			float uB = last ? 11 / 64F : 1 / 64F;
			float fv0 = last ? 1 / 32F : v1 - 0.5F / 32;
			float fv1 = last ? 0 : v1 - 0.5F / 32;
			quad(bt, 3, bt, 0, bt, 6, bt, 9, uA, fv0, uB, fv0, uB, fv1, uA, fv1);
		}
	}

	/** A quad of four points (each an array and the offset of its x), with its texture coordinates; positions in pixels. */
	private static void quad(float[] p0, int o0, float[] p1, int o1, float[] p2, int o2, float[] p3, int o3, float u0, float v0, float u1,
		float v1, float u2, float v2, float u3, float v3) {
		float ax = p2[o2] - p0[o0];
		float ay = p2[o2 + 1] - p0[o0 + 1];
		float az = p2[o2 + 2] - p0[o0 + 2];
		float bx = p3[o3] - p1[o1];
		float by = p3[o3 + 1] - p1[o1 + 1];
		float bz = p3[o3 + 2] - p1[o1 + 2];
		nx = ay * bz - az * by;
		ny = az * bx - ax * bz;
		nz = ax * by - ay * bx;
		float l = nx * nx + ny * ny + nz * nz;
		if (l < 1e-12F) {
			nx = 0;
			ny = 0;
			nz = 1;
		} else {
			l = (float) Math.sqrt(l);
			nx /= l;
			ny /= l;
			nz /= l;
		}
		vertex(p0, o0, u0, v0);
		vertex(p1, o1, u1, v1);
		vertex(p2, o2, u2, v2);
		vertex(p3, o3, u3, v3);
		// 1.8.9 writes a byte normal as (int) x * 127, so only whole axes survive vertex by vertex: the quad's true normal, packed
		// properly, onto its four vertices.
		buffer.postNormal(nx, ny, nz);
	}

	private static void vertex(float[] p, int o, float u, float v) {
		buffer.vertex(p[o] / 16, p[o + 1] / 16, p[o + 2] / 16).texture(u, v).normal(nx, ny, nz).nextVertex();
	}
}

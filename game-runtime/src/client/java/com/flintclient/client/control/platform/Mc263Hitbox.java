/*
 * Parts adapted from Combat Hitboxes (combat-hitbox) by Sootysplash, licensed under the Apache License 2.0:
 * http://www.apache.org/licenses/LICENSE-2.0 (full text in META-INF/licenses/Apache-2.0-CombatHitboxes.txt). Changed for
 * Flint: Flint's settings model, its kinds of entity, reach colors and distance limit.
 */
package com.flintclient.client.control.platform;

import com.flintclient.client.FlintClient;
import com.flintclient.client.control.feature.Mods;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.PlayerMods.Hitbox;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Hitbox, as combat-hitbox draws Minecraft's F3+B hitboxes: Minecraft still decides when they show (F3+B, or the module's
 * toggle key, which flips the same switch) and for which entities (not invisible ones, not you in first person, only ones on
 * screen); this draws each one instead of Minecraft: the box in the base color (or the target, hurt, in-reach or kind's
 * color), an optional outline under it, the position point, the seat box of a rider, the eye line, the ender dragon's
 * parts and the look direction as a line or Minecraft's arrow, with the line width switching to the second one past the
 * set distance. Stuck arrows and bee stingers can be hidden. Fault-isolated.
 */
public final class Mc263Hitbox {
	private static final HookGuard GUARD = new HookGuard("hitbox",
		(path, error) -> FlintClient.LOGGER.warn("Flint: the {} hook failed; it's off for this session", path, error));
	private static final int HITBOX = Mods.index(Hitbox.ID);
	/** Minecraft's seat box color (yellow) and ender dragon part color (lime). */
	private static final int SEAT = 0xFFFFFF00;
	private static final int DRAGON_PART = ARGB.colorFromFloat(1.0F, 0.25F, 1.0F, 0.0F);
	/** Where Minecraft hands Flint the hitboxes while extracting entities (1.21.10): drawn once the gizmo collection opens. */
	private static final int QUEUE = 512;
	private static final Entity[] QUEUED = new Entity[QUEUE];
	private static final float[] QUEUED_TICKS = new float[QUEUE];
	private static int queued;
	private static boolean keyWas;
	private static int drawn;

	private Mc263Hitbox() {
	}

	private static boolean on() {
		return GUARD.on() && Mods.on(HITBOX);
	}

	/**
	 * Minecraft is about to draw {@code entity}'s hitbox (it passed F3+B's own checks): true when Flint drew it instead (or
	 * leaves it out on purpose), so Minecraft draws nothing.
	 */
	public static boolean draw(Entity entity, float partialTicks) {
		if (!on()) {
			return false;
		}
		try {
			drawOne(entity, partialTicks, Mods.state(HITBOX));
			return true;
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
			return false;
		}
	}

	/** Minecraft 1.21.10 hands the hitbox over while extracting entities: kept for {@link #frame}. True when Flint takes it. */
	public static boolean queue(Entity entity, float partialTicks) {
		if (!on()) {
			return false;
		}
		if (queued >= QUEUE) {
			// Full (a crowd): Minecraft draws this one itself rather than nobody drawing it.
			return false;
		}
		QUEUED[queued] = entity;
		QUEUED_TICKS[queued] = partialTicks;
		queued++;
		return true;
	}

	/** From the frame's gizmo collection: the hitboxes queued while entities were extracted (1.21.10; none elsewhere). */
	public static void frame() {
		int n = queued;
		queued = 0;
		if (n == 0 || !on()) {
			java.util.Arrays.fill(QUEUED, 0, n, null);
			return;
		}
		try {
			ModuleState state = Mods.state(HITBOX);
			for (int i = 0; i < n; i++) {
				drawOne(QUEUED[i], QUEUED_TICKS[i], state);
				QUEUED[i] = null;
			}
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
		} finally {
			// No entity kept past its frame, even after a failure.
			java.util.Arrays.fill(QUEUED, 0, n, null);
		}
	}

	/** Hide stuck arrows: no arrows or bee stingers in players while the module is on and asks. */
	public static int stuck(int count) {
		return count > 0 && on() && Mods.state(HITBOX).bool(Hitbox.HIDE_ARROWS) ? 0 : count;
	}

	/** Each client tick: the toggle key flips Minecraft's own hitbox switch (F3+B). */
	static void tick(boolean playing) {
		if (!GUARD.on()) {
			return;
		}
		try {
			boolean down = playing && Mods.on(HITBOX) && Mc263Features.keyHeld(Mods.state(HITBOX).text(Hitbox.TOGGLE_KEY));
			if (down && !keyWas) {
				flip();
			}
			keyWas = down;
			syncShown();
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
		}
	}

	private static void flip() {
		Minecraft.getInstance().debugEntries.toggleStatus(DebugScreenEntries.ENTITY_HITBOXES);
	}

	private static boolean shown() {
		return Minecraft.getInstance().debugEntries.isCurrentlyEnabled(DebugScreenEntries.ENTITY_HITBOXES);
	}

	/** The world the shown switch was last matched to, and what the switch and the game said then. */
	private static @org.jspecify.annotations.Nullable Object shownWorld;
	private static boolean settingWas;
	private static boolean stateWas;

	/**
	 * Hitboxes shown: the card's switch follows Minecraft's (F3+B, the toggle key) and switches it; with Remember toggle, a
	 * world you join starts the way you left them (Minecraft itself forgets on a restart).
	 */
	private static void syncShown() {
		Minecraft mc = Minecraft.getInstance();
		if (!Mods.on(HITBOX) || mc.level == null) {
			shownWorld = null;
			return;
		}
		ModuleState s = Mods.state(HITBOX);
		boolean now = shown();
		boolean wanted = s.bool(Hitbox.SHOWN);
		if (mc.level != shownWorld) {
			shownWorld = mc.level;
			if (now != wanted) {
				if (s.bool(Hitbox.REMEMBER)) {
					flip();
					now = wanted;
				} else {
					remember(s, now);
				}
			}
		} else if (wanted != settingWas) {
			if (now != wanted) {
				flip();
				now = wanted;
			}
		} else if (now != stateWas) {
			remember(s, now);
		}
		settingWas = s.bool(Hitbox.SHOWN);
		stateWas = now;
	}

	private static void remember(ModuleState s, boolean now) {
		if (s.set(Hitbox.SHOWN, now)) {
			com.flintclient.client.control.ControlState.settings().recordChange(s.id());
			com.flintclient.client.control.ControlState.saveAll();
		}
	}

	/** Draw over entity: everything scaled toward the camera by this (1: left where it is), so it lies in front of the model. */
	private static double pull = 1;
	private static Vec3 eye = Vec3.ZERO;

	/**
	 * {@code p} moved toward the camera by {@link #pull}: the same spot on screen (it stays on the line from the eye), only
	 * nearer, so the entity's model no longer covers it.
	 */
	private static Vec3 at(Vec3 p) {
		return pull == 1 ? p : eye.add(p.subtract(eye).scale(pull));
	}

	private static AABB at(AABB b) {
		if (pull == 1) {
			return b;
		}
		Vec3 lo = at(new Vec3(b.minX, b.minY, b.minZ));
		Vec3 hi = at(new Vec3(b.maxX, b.maxY, b.maxZ));
		return new AABB(lo.x, lo.y, lo.z, hi.x, hi.y, hi.z);
	}

	/** Sets {@link #pull} for a box: brought nearer by its own size, so even its far edges lie in front of the model. */
	private static void pullFor(AABB box, boolean on) {
		pull = 1;
		if (!on) {
			return;
		}
		eye = com.flintclient.client.compat.McCompat.mainCamera().position();
		Vec3 centre = box.getCenter();
		double distance = centre.distanceTo(eye);
		double size = Math.sqrt(box.getXsize() * box.getXsize() + box.getYsize() * box.getYsize() + box.getZsize() * box.getZsize());
		if (distance > 1e-3) {
			pull = Math.max(0.05, (distance - size) / distance);
		}
	}

	/** Hitboxes Flint drew since the last call (for the dev tour). */
	public static int drawnAndReset() {
		int n = drawn;
		drawn = 0;
		return n;
	}

	private static int argb(ModuleState s, com.flintclient.client.control.model.RgbSetting color,
		com.flintclient.client.control.model.IntSetting opacity) {
		return Math.round(s.integer(opacity) * 2.55F) << 24 | s.rgb(color);
	}

	/** A box's twelve edges, solid (as Minecraft draws them) or in dashes of the dash length. */
	private static void box(AABB box, int color, float width, boolean dashed, ModuleState s) {
		if (!dashed) {
			Gizmos.cuboid(at(box), GizmoStyle.stroke(color, width));
			return;
		}
		double dash = Math.max(0.02, s.decimal(Hitbox.DASH_LENGTH));
		double x0 = box.minX;
		double y0 = box.minY;
		double z0 = box.minZ;
		double x1 = box.maxX;
		double y1 = box.maxY;
		double z1 = box.maxZ;
		for (int i = 0; i < 4; i++) {
			// The four edges along each axis, at each corner of the other two.
			double a = (i & 1) == 0 ? y0 : y1;
			double b = (i & 2) == 0 ? z0 : z1;
			dashes(x0, a, b, x1, a, b, dash, color, width);
			double c = (i & 1) == 0 ? x0 : x1;
			dashes(c, y0, b, c, y1, b, dash, color, width);
			double d = (i & 2) == 0 ? y0 : y1;
			dashes(c, d, z0, c, d, z1, dash, color, width);
		}
	}

	/** A line from one point to another as dashes {@code dash} long with gaps as long; the last dash ends at the end point. */
	private static void dashes(double ax, double ay, double az, double bx, double by, double bz, double dash, int color, float width) {
		double length = Math.sqrt((bx - ax) * (bx - ax) + (by - ay) * (by - ay) + (bz - az) * (bz - az));
		if (length < 1e-6) {
			return;
		}
		// Whole dash-and-gap pairs, so both ends of every edge are dashes and the corners read.
		int n = Math.max(1, (int) Math.round((length + dash) / (2 * dash)));
		double step = length / (2 * n - 1);
		for (int k = 0; k < n; k++) {
			double t0 = 2 * k * step / length;
			double t1 = Math.min(1, (2 * k + 1) * step / length);
			Gizmos.line(at(new Vec3(ax + (bx - ax) * t0, ay + (by - ay) * t0, az + (bz - az) * t0)),
				at(new Vec3(ax + (bx - ax) * t1, ay + (by - ay) * t1, az + (bz - az) * t1)), color, width);
		}
	}

	private static void drawOne(Entity entity, float partialTicks, ModuleState s) {
		Minecraft mc = Minecraft.getInstance();
		LocalPlayer player = mc.player;
		if (player == null) {
			return;
		}
		if (s.bool(Hitbox.SKIP_FIREWORKS) && entity instanceof FireworkRocketEntity) {
			return;
		}
		if (s.bool(Hitbox.HIDE_F1) && com.flintclient.client.compat.McCompat.hud().isHidden()) {
			return;
		}
		Hitbox.Group group = Mc263World.groupOf(entity);
		if (!s.bool(group.enabled())) {
			return;
		}
		boolean aimed = mc.hitResult instanceof EntityHitResult hit && hit.getEntity() == entity;
		if (s.bool(group.onlyTargeted()) && !aimed) {
			return;
		}
		int show = s.option(Hitbox.SHOW);
		if (show == 2 || show == 1 && !aimed) {
			return;
		}
		double distance = player.distanceTo(entity);
		if (s.bool(Hitbox.LIMIT) && distance > s.integer(Hitbox.DISTANCE)) {
			return;
		}
		Vec3 latest = entity.position();
		Vec3 current = entity.getPosition(partialTicks);
		Vec3 offset = current.subtract(latest);
		AABB box = entity.getBoundingBox().move(offset);
		boolean inReach = entity != player && entity instanceof LivingEntity
			&& box.distanceToSqr(player.getEyePosition(partialTicks)) <= player.entityInteractionRange() * player.entityInteractionRange();
		if (s.bool(Hitbox.ONLY_HITTABLE) && !inReach) {
			return;
		}
		float kindWidth = s.decimal(group.width());
		float width = kindWidth > 0 ? kindWidth : distance > s.decimal(Hitbox.DISTANCE_2) ? s.decimal(Hitbox.WIDTH_2) : s.decimal(Hitbox.WIDTH);
		int color;
		if (s.bool(Hitbox.DAMAGED) && entity instanceof LivingEntity living && living.hurtTime != 0) {
			color = argb(s, Hitbox.DAMAGED_COLOR, Hitbox.DAMAGED_OPACITY);
		} else if (s.bool(Hitbox.TARGET) && aimed) {
			color = argb(s, Hitbox.TARGET_COLOR, Hitbox.TARGET_OPACITY);
		} else if (s.bool(Hitbox.HITTABLE) && inReach) {
			color = Math.round(s.integer(Hitbox.MAIN_OPACITY) * 2.55F) << 24 | s.rgb(Hitbox.HITTABLE_COLOR);
		} else {
			int own = s.rgb(group.color());
			color = Math.round(s.integer(Hitbox.MAIN_OPACITY) * 2.55F) << 24 | (own == 0xFFFFFF ? s.rgb(Hitbox.MAIN_COLOR) : own);
		}
		pullFor(box, s.bool(Hitbox.DRAW_OVER));
		if (s.bool(Hitbox.FILL) && s.integer(Hitbox.FILL_OPACITY) > 0) {
			Gizmos.cuboid(at(box), GizmoStyle.fill(argb(s, Hitbox.FILL_COLOR, Hitbox.FILL_OPACITY)));
		}
		boolean dashed = s.bool(Hitbox.DASHED);
		if (s.bool(Hitbox.OUTLINE)) {
			box(box, argb(s, Hitbox.OUTLINE_COLOR, Hitbox.OUTLINE_OPACITY), width * s.decimal(Hitbox.OUTLINE_SIZE), dashed, s);
		}
		box(box, color, width, dashed, s);
		Gizmos.point(at(current), color, 2.0F);
		Entity vehicle = entity.getVehicle();
		if (vehicle != null) {
			float half = Math.min(vehicle.getBbWidth(), entity.getBbWidth()) / 2.0F;
			Vec3 seat = vehicle.getPassengerRidingPosition(entity).add(offset);
			Gizmos.cuboid(at(new AABB(seat.x - half, seat.y, seat.z - half, seat.x + half, seat.y + 0.0625, seat.z + half)), GizmoStyle.stroke(SEAT, width));
		}
		if (entity instanceof LivingEntity && s.bool(Hitbox.EYE_LEVEL)) {
			double eye = box.minY + entity.getEyeHeight();
			Gizmos.cuboid(at(new AABB(box.minX, eye - 0.01F, box.minZ, box.maxX, eye + 0.01F, box.maxZ)),
				GizmoStyle.stroke(argb(s, Hitbox.EYE_COLOR, Hitbox.EYE_OPACITY), s.decimal(Hitbox.EYE_WIDTH) > 0 ? s.decimal(Hitbox.EYE_WIDTH) : width));
		}
		if (entity instanceof EnderDragon dragon) {
			for (Entity part : dragon.getSubEntities()) {
				Vec3 partOffset = part.getPosition(partialTicks).subtract(part.position());
				Gizmos.cuboid(at(part.getBoundingBox().move(partOffset)), GizmoStyle.stroke(DRAGON_PART));
			}
		}
		if (s.bool(Hitbox.LOOK)) {
			Vec3 eyes = current.add(0.0, entity.getEyeHeight(), 0.0);
			Vec3 end = eyes.add(entity.getViewVector(partialTicks).scale(2.0));
			int look = argb(s, Hitbox.LOOK_COLOR, Hitbox.LOOK_OPACITY);
			float lookWidth = s.decimal(Hitbox.LOOK_WIDTH) > 0 ? s.decimal(Hitbox.LOOK_WIDTH) : width;
			if (s.bool(Hitbox.LOOK_LINE)) {
				Gizmos.line(at(eyes), at(end), look, lookWidth);
			} else {
				Gizmos.arrow(at(eyes), at(end), look, lookWidth);
			}
		}
		pull = 1;
		drawn++;
	}
}

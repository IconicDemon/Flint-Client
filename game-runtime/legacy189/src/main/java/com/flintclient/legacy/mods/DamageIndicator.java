package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.ServerRules;
import com.flintclient.client.control.hud.render.HudLooks;
import com.flintclient.legacy.module.HudBackend;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.HitResult;

/**
 * The living thing you look at within Range blocks (not through walls), with its health, absorption and armour, as 26.x finds it:
 * the crosshair's own entity, else the nearest along your view within the range (as Minecraft picks its target, each hitbox grown
 * by its pick radius) that no block stands in front of. Never an invisible thing, nor another player where the server's rules
 * keep players' health hidden. The shared view draws it. The 1.8.9 backend of Damage Indicator.
 */
public final class DamageIndicator extends HudBackend {
	private static final HudLooks.Target LOOK = new HudLooks.Target();

	public DamageIndicator() {
		super("damage_indicator", "damageindicator");
	}

	/** What to show, or null with nothing alive looked at. */
	public static HudLooks.Target look(int range) {
		Minecraft mc = Minecraft.getInstance();
		Entity camera = mc.getCamera();
		LocalClientPlayerEntity p = mc.player;
		if (mc.world == null || camera == null || p == null) {
			return null;
		}
		boolean players = ServerRules.playerHealthShown();
		LivingEntity found = null;
		HitResult hit = mc.crosshairTarget;
		if (hit != null && hit.type == HitResult.Type.ENTITY && hit.entity instanceof LivingEntity) {
			LivingEntity living = (LivingEntity) hit.entity;
			found = !living.isInvisibleTo(p) && (players || !(living instanceof PlayerEntity)) ? living : null;
		} else {
			found = along(mc, camera, p, range, players);
		}
		if (found == null || !found.isAlive()) {
			return null;
		}
		LOOK.id = found.getNetworkId();
		LOOK.name = found.getDisplayName().getString();
		LOOK.health = found.getHealth();
		LOOK.maxHealth = Math.max(1, found.getMaxHealth());
		LOOK.absorption = found.getAbsorption();
		LOOK.armor = found.getArmorProtection();
		return LOOK;
	}

	/** The nearest living thing along the view within {@code range}, in front of any block, or null. */
	private static LivingEntity along(Minecraft mc, Entity camera, LocalClientPlayerEntity p, int range, boolean players) {
		Vec3d eye = camera.getEyePosition(1.0F);
		Vec3d look = camera.getRotationVector(1.0F);
		Vec3d end = eye.add(look.x * range, look.y * range, look.z * range);
		HitResult wall = camera.rayTrace(range, 1.0F);
		double nearest = wall != null && wall.type == HitResult.Type.BLOCK && wall.facePos != null ? eye.distanceTo(wall.facePos) : range;
		Box area = camera.getShape().expanded(look.x * range, look.y * range, look.z * range).grown(1, 1, 1);
		List<Entity> near = mc.world.getEntities(camera, area);
		LivingEntity found = null;
		for (int i = 0; i < near.size(); i++) {
			Entity e = near.get(i);
			if (!(e instanceof LivingEntity) || !e.hasCollision() || e.isInvisibleTo(p) || !players && e instanceof PlayerEntity
				|| (e instanceof PlayerEntity && ((PlayerEntity) e).isSpectator())) {
				continue;
			}
			float pad = e.getPickRadius();
			Box box = e.getShape().grown(pad, pad, pad);
			double distance;
			if (box.contains(eye)) {
				distance = 0;
			} else {
				HitResult through = box.clip(eye, end);
				if (through == null) {
					continue;
				}
				distance = eye.distanceTo(through.facePos);
			}
			if (distance < nearest) {
				nearest = distance;
				found = (LivingEntity) e;
			}
		}
		return found;
	}
}

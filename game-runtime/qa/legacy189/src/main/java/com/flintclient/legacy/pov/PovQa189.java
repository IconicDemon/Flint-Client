package com.flintclient.legacy.pov;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entities;
import net.minecraft.entity.Entity;

/** Dev tours only (FlintQA {@code call}): a scripted fight to record, as the player's own clicks would make it. */
public final class PovQa189 {
	private PovQa189() {
	}

	/** Turns to the nearest entity of a type (1.8.9 name, e.g. Zombie) and hits it as a left click does. */
	public static String attack(String type) {
		Minecraft mc = Minecraft.getInstance();
		Entity target = nearest(mc, type);
		if (target == null) {
			return "no " + type;
		}
		face(mc, target);
		mc.player.swingArm();
		mc.interactionManager.attackEntity(mc.player, target);
		return "hit " + type + " at " + Math.round(Math.sqrt(target.squaredDistanceTo(mc.player)) * 10) / 10.0 + " blocks";
	}

	/** Turns to the nearest entity of a type. */
	public static String face(String type) {
		Minecraft mc = Minecraft.getInstance();
		Entity target = nearest(mc, type);
		if (target == null) {
			return "no " + type;
		}
		face(mc, target);
		return "facing " + type;
	}

	private static void face(Minecraft mc, Entity target) {
		double dx = target.x - mc.player.x;
		double dz = target.z - mc.player.z;
		double dy = target.y + target.getEyeHeight() * 0.8 - (mc.player.y + mc.player.getEyeHeight());
		float yaw = (float) (Math.atan2(dz, dx) * 180.0 / Math.PI) - 90F;
		float pitch = (float) -(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * 180.0 / Math.PI);
		mc.player.yaw = yaw;
		mc.player.pitch = pitch;
		mc.player.headYaw = yaw;
	}

	private static Entity nearest(Minecraft mc, String type) {
		Entity best = null;
		double bestD = Double.MAX_VALUE;
		for (Entity e : mc.world.getEntities()) {
			if (e == mc.player || !type.equalsIgnoreCase(Entities.getKey(e))) {
				continue;
			}
			double d = e.squaredDistanceTo(mc.player);
			if (d < bestD) {
				bestD = d;
				best = e;
			}
		}
		return best;
	}
}

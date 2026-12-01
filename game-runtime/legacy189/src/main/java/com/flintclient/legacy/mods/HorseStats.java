package com.flintclient.legacy.mods;

import com.flintclient.legacy.module.HudBackend;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.attribute.EntityAttributes;
import net.minecraft.entity.living.mob.passive.animal.HorseBaseEntity;
import net.minecraft.world.HitResult;

/**
 * The horse you ride (else, with When looking, the one under the crosshair): its speed in blocks a second, its jump height in
 * blocks and its health, as 26.x reads them (the speed attribute times 42.16; the jump stepped through Minecraft's per-tick
 * physics). The shared view shows them. The 1.8.9 backend of Horse Stats.
 */
public final class HorseStats extends HudBackend {
	public HorseStats() {
		super("horse_stats", "horses");
	}

	/** Speed, jump, health and max health into {@code out}; false with no horse. */
	public static boolean read(boolean looking, double[] out) {
		Minecraft mc = Minecraft.getInstance();
		LocalClientPlayerEntity p = mc.player;
		if (p == null || mc.world == null) {
			return false;
		}
		Entity target = p.vehicle;
		if (!(target instanceof HorseBaseEntity) && looking) {
			HitResult hit = mc.crosshairTarget;
			target = hit != null && hit.type == HitResult.Type.ENTITY ? hit.entity : null;
		}
		if (!(target instanceof HorseBaseEntity)) {
			return false;
		}
		HorseBaseEntity horse = (HorseBaseEntity) target;
		out[0] = horse.getAttribute(EntityAttributes.MOVEMENT_SPEED).get() * 42.16;
		out[1] = jumpHeight(horse.getCustomJumpStrength());
		out[2] = horse.getHealth();
		out[3] = horse.getMaxHealth();
		return true;
	}

	/** The peak height of a jump with this initial upward speed (gravity 0.08, drag 0.98 a tick), as on 26.x. */
	static double jumpHeight(double strength) {
		double height = 0;
		double velocity = strength;
		while (velocity > 0) {
			height += velocity;
			velocity = (velocity - 0.08) * 0.98;
		}
		return height;
	}
}

package com.flintclient.client.control.platform;

import com.flintclient.client.control.feature.HurtTints;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/**
 * Damage Tint's kinds of damage on 1.19.2 and 1.19, which send no damage events: the server tells a hurt by an entity event
 * ({@link #ofEvent}: a hit, fire, or thorns, drowning, berry bushes and freezing). A plain hurt's kind is worked out from what
 * the client sees as it comes ({@link #guess}). A damage source here is only the one Flint works out for your own hit landing.
 */
final class DamageKinds {
	/** Your last fall (blocks) and the tick you landed from it, for a fall hurt that follows. */
	private static float falling;
	private static int landedAt = Integer.MIN_VALUE;

	private DamageKinds() {
	}

	static int of(DamageSource source) {
		if (source.isFall()) {
			return HurtTints.FALL;
		}
		if (source.isFire()) {
			return HurtTints.FIRE;
		}
		if (source.isExplosion()) {
			return HurtTints.EXPLOSION;
		}
		if (source.isProjectile()) {
			return HurtTints.PROJECTILE;
		}
		if (source.isMagic()) {
			return HurtTints.MAGIC;
		}
		if (source.getDirectEntity() instanceof LivingEntity) {
			return HurtTints.HIT;
		}
		return HurtTints.OTHER;
	}

	/** A plain hurt's kind, from what is around {@code entity} now. */
	static int guess(LivingEntity entity) {
		Level level = entity.getLevel();
		AABB box = entity.getBoundingBox();
		boolean projectile = !level.getEntitiesOfClass(Projectile.class, box.inflate(1.5), p -> !p.isRemoved()).isEmpty();
		boolean swung = !level.getEntitiesOfClass(LivingEntity.class, box.inflate(5.0), e -> e != entity && e.swinging).isEmpty();
		LocalPlayer player = Minecraft.getInstance().player;
		boolean self = entity == player;
		boolean fell = self && entity.tickCount - landedAt >= 0 && entity.tickCount - landedAt <= 3;
		boolean magic = self && (player.hasEffect(MobEffects.POISON) || player.hasEffect(MobEffects.WITHER));
		return HurtTints.guess(projectile, swung, fell, entity.isOnFire(), magic);
	}

	/** Each client tick while the tint is on: your falls, so a fall hurt after landing is told apart. */
	static void watch() {
		LocalPlayer player = Minecraft.getInstance().player;
		if (player == null) {
			return;
		}
		if (player.fallDistance > 0) {
			falling = Math.max(falling, player.fallDistance);
		} else if (player.isOnGround()) {
			if (falling > 3.0F) {
				landedAt = player.tickCount;
			}
			falling = 0;
		}
	}

	static int ofEvent(byte id) {
		return switch (id) {
			case 2 -> HurtTints.HIT;
			case 37 -> HurtTints.FIRE;
			case 33, 36, 44, 57 -> HurtTints.OTHER;
			default -> HurtTints.NONE;
		};
	}
}

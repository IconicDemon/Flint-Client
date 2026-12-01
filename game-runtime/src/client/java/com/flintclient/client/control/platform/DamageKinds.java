package com.flintclient.client.control.platform;

import com.flintclient.client.control.feature.HurtTints;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;

/**
 * Damage Tint's kinds of damage from the damage source the server sent (1.19.4 and later send its type with every hurt). The
 * type's own key first (always there), then its tag (sent with the registries) for the types a data pack adds.
 */
final class DamageKinds {
	private DamageKinds() {
	}

	static int of(DamageSource source) {
		if (source.is(DamageTypes.MACE_SMASH)) {
			return HurtTints.MACE;
		}
		if (source.is(DamageTypes.FALL) || source.is(DamageTypeTags.IS_FALL)) {
			return HurtTints.FALL;
		}
		if (source.is(DamageTypes.IN_FIRE) || source.is(DamageTypes.LAVA) || source.is(DamageTypes.HOT_FLOOR) || source.is(DamageTypeTags.IS_FIRE)) {
			return HurtTints.FIRE;
		}
		if (source.is(DamageTypeTags.IS_EXPLOSION)) {
			return HurtTints.EXPLOSION;
		}
		if (source.is(DamageTypeTags.IS_PROJECTILE)) {
			return HurtTints.PROJECTILE;
		}
		if (source.is(DamageTypes.MAGIC) || source.is(DamageTypes.INDIRECT_MAGIC) || source.is(DamageTypes.WITHER)
			|| source.is(DamageTypes.DRAGON_BREATH) || source.is(DamageTypes.SONIC_BOOM)) {
			return HurtTints.MAGIC;
		}
		if (source.is(DamageTypes.PLAYER_ATTACK) || source.is(DamageTypes.MOB_ATTACK) || source.is(DamageTypes.MOB_ATTACK_NO_AGGRO)
			|| source.getDirectEntity() instanceof LivingEntity) {
			return HurtTints.HIT;
		}
		return HurtTints.OTHER;
	}

	/** A plain hurt event's kind (servers from 1.19.4 on name every hurt, so this is a hit). */
	static int guess(LivingEntity entity) {
		return HurtTints.HIT;
	}

	/** Each client tick while the tint is on (1.19 watches your falls here). */
	static void watch() {
	}

	/** An entity event's kind of hurt (1.19.2 and before tell the hurt this way), or {@link HurtTints#NONE} for no hurt. */
	static int ofEvent(byte id) {
		return switch (id) {
			case 2 -> HurtTints.HIT;
			case 37 -> HurtTints.FIRE;
			case 33, 36, 44, 57 -> HurtTints.OTHER;
			default -> HurtTints.NONE;
		};
	}
}

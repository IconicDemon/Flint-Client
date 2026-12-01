package com.flintclient.client.control.platform;

import com.flintclient.client.FlintClient;
import com.flintclient.client.control.feature.HurtTints;
import com.flintclient.client.control.feature.Mods;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.PlayerMods.DamageTint;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.jspecify.annotations.Nullable;

/**
 * Damage Tint's hurt tint on the modern lines: the server's damage events (and, before 1.19.4, its hurt entity events) note what
 * hurt each entity and when ({@link HurtTints}); Minecraft's overlay texture gets one red row per kind of damage, each fading
 * across its columns, written only when a colour or the opacity changes; and each hurt entity's overlay coordinates point at
 * its kind's row and its fade step, so the tint is drawn by Minecraft's own entity shaders, for as long as the tint time says.
 * Nothing is made per frame. Off: Minecraft's own overlay rows and coordinates. Fault-isolated.
 */
public final class Mc263DamageTint {
	private static final HookGuard GUARD = new HookGuard("damage tint",
		(path, error) -> FlintClient.LOGGER.warn("Flint: the {} hook failed; it's off for this session", path, error));
	private static final int TINT = Mods.index(DamageTint.ID);
	/** Whether the overlay texture holds the tint's rows now (and the coordinates point into them). */
	private static boolean owns;
	private static long written = Long.MIN_VALUE;
	/** The world the table of hurts is for: a new one (a world change, a new server) starts it empty. */
	private static @Nullable Object world;
	/** Tinted draws by kind since the last {@link #qaProbe} (for the dev tour). */
	private static final int[] TINTED = new int[HurtTints.KINDS];

	private Mc263DamageTint() {
	}

	private static boolean wanted() {
		return GUARD.on() && Mods.on(TINT) && Mods.state(TINT).bool(DamageTint.ENTITY);
	}

	/**
	 * Each client tick, from Animations' overlay upkeep: true while the tint owns the overlay texture's red rows (Animations then
	 * leaves them alone, and writes its own again once this lets go).
	 */
	public static boolean overlay(DynamicTexture texture) {
		if (!wanted()) {
			owns = false;
			written = Long.MIN_VALUE;
			return false;
		}
		try {
			Object level = Minecraft.getInstance().level;
			if (level != world) {
				world = level;
				HurtTints.clear();
			}
			ModuleState s = Mods.state(TINT);
			DamageKinds.watch();
			long look = HurtTints.look(s);
			if (look != written || !owns) {
				NativeImage pixels = texture.getPixels();
				if (pixels == null) {
					return false;
				}
				for (int y = 0; y < HurtTints.KINDS; y++) {
					for (int x = 0; x < HurtTints.STEPS; x++) {
						pixels.setPixel(x, y, HurtTints.pixel(s, y, x));
					}
				}
				texture.upload();
				written = look;
			}
			owns = true;
			return true;
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
			owns = false;
			return false;
		}
	}

	/** The server says {@code entity} was hurt by {@code source} (1.19.4 and later; your own hit landing on 1.19.2). */
	public static void damaged(LivingEntity entity, DamageSource source) {
		if (!wanted()) {
			return;
		}
		try {
			HurtTints.hurt(entity.getId(), entity.tickCount, DamageKinds.of(source));
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
		}
	}

	/** An entity event: before 1.19.4, a hurt (2) or one of its kinds (fire, thorns, drowning...). */
	public static void event(LivingEntity entity, byte id) {
		if (!wanted()) {
			return;
		}
		int kind = DamageKinds.ofEvent(id);
		if (kind == HurtTints.NONE) {
			return;
		}
		// A plain hurt the same tick as a damage event (or Flint's own landed hit) keeps the kind that one gave.
		if (kind == HurtTints.HIT && HurtTints.recent(entity.getId(), entity.tickCount, 0) != HurtTints.NONE) {
			return;
		}
		if (kind == HurtTints.HIT) {
			try {
				kind = DamageKinds.guess(entity);
			} catch (RuntimeException | LinkageError e) {
				GUARD.fail(e);
			}
		}
		HurtTints.hurt(entity.getId(), entity.tickCount, kind);
	}

	/** The server showed critical hit particles on {@code entity}: its hit was a critical one. */
	public static void crit(@Nullable Entity entity) {
		if (entity != null && wanted()) {
			HurtTints.crit(entity.getId(), entity.tickCount);
		}
	}

	/** For the dev tour: whether the tint holds the overlay, and the tinted draws of each kind since the last call. */
	public static String qaProbe() {
		String out = "owns=" + owns + " tinted=" + java.util.Arrays.toString(TINTED);
		java.util.Arrays.fill(TINTED, 0);
		return out;
	}

	/**
	 * Minecraft's overlay coordinates {@code original} for {@code entity} ({@code LivingEntityRenderer.getOverlayCoords}): its kind's
	 * row at its fade step while tinted, else Minecraft's white flash without the red.
	 */
	public static int coords(@Nullable LivingEntity entity, int original) {
		if (!owns || entity == null) {
			return original;
		}
		try {
			ModuleState s = Mods.state(TINT);
			float partial = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
			int step = HurtTints.step(s, entity.getId(), entity.tickCount, partial, entity.hurtTime, entity.hurtDuration, entity.deathTime > 0);
			if (step == HurtTints.NONE) {
				// Minecraft's u (the white flash), on its no-red row.
				return original & 0xFFFF | 10 << 16;
			}
			int kind = HurtTints.kind(entity.getId());
			TINTED[kind]++;
			return step | kind << 16;
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
			return original;
		}
	}
}

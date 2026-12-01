package com.flintclient.client.control.feature;

import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.PlayerMods.DamageTint;

/**
 * Damage Tint's hurt tint, the part every line shares: which kind of damage last hurt each entity and when (from the server's
 * damage events), and how strong its tint is now. A fixed table keyed by entity id, so nothing is made while you play. The
 * modern lines draw the tint through Minecraft's overlay texture: its 8 red rows (Minecraft uses only one) become one row per
 * kind of damage, and each row's 16 columns the tint fading away; 1.8.9 takes the colour and strength straight from here.
 * Pure: the lines hand in entity ids and ticks.
 */
public final class HurtTints {
	/** The kinds of damage, each a row of the overlay texture (Minecraft's own red row, 3, is a melee hit). */
	public static final int OTHER = 0;
	public static final int CRIT = 1;
	public static final int PROJECTILE = 2;
	public static final int HIT = 3;
	public static final int FALL = 4;
	public static final int FIRE = 5;
	public static final int MAGIC = 6;
	public static final int EXPLOSION = 7;
	/** A mace's smash: the overlay texture's row 8, one Minecraft never uses (it reads rows 3 and 10). */
	public static final int MACE = 8;
	public static final int KINDS = 9;
	/** Fade steps (the overlay texture's columns): 0 full strength, 15 nearly gone. */
	public static final int STEPS = 16;
	/** No tint now. */
	public static final int NONE = -1;

	private static final int SIZE = 512;
	private static final int MASK = SIZE - 1;
	private static final int[] IDS = new int[SIZE];
	private static final int[] AT = new int[SIZE];
	private static final byte[] KIND = new byte[SIZE];
	private static final boolean[] USED = new boolean[SIZE];

	private HurtTints() {
	}

	private static int slot(int id) {
		int h = id * 0x9E3779B1;
		return (h ^ h >>> 15) & MASK;
	}

	/** {@code id} was hurt by {@code kind} at its tick {@code tick}. */
	public static void hurt(int id, int tick, int kind) {
		int i = slot(id);
		IDS[i] = id;
		AT[i] = tick;
		KIND[i] = (byte) kind;
		USED[i] = true;
	}

	/** The kind of {@code id}'s last hurt, if it was within {@code ticks} of {@code tick}; else {@link #NONE}. */
	public static int recent(int id, int tick, int ticks) {
		int i = slot(id);
		return USED[i] && IDS[i] == id && tick - AT[i] >= 0 && tick - AT[i] <= ticks ? KIND[i] : NONE;
	}

	/** The server showed crit particles on {@code id}: its hit this tick (or the last) was critical. */
	public static void crit(int id, int tick) {
		int i = slot(id);
		if (USED[i] && IDS[i] == id && tick - AT[i] >= 0 && tick - AT[i] <= 1) {
			KIND[i] = CRIT;
		}
	}

	/**
	 * The kind of a hurt the server didn't name (1.8.9's and 1.19.2's servers only say "hurt"), from what the client saw as it
	 * came: a projectile at the entity, someone close by swinging (a melee hit, even on a burning entity), your own landing from a
	 * fall, the entity burning, your own harmful effect. Anything else is a hit.
	 */
	public static int guess(boolean projectileNear, boolean swungNear, boolean fell, boolean burning, boolean magic) {
		if (projectileNear) {
			return PROJECTILE;
		}
		if (swungNear) {
			return HIT;
		}
		if (fell) {
			return FALL;
		}
		if (burning) {
			return FIRE;
		}
		return magic ? MAGIC : HIT;
	}

	/** Forgets every entity (a new world). */
	public static void clear() {
		java.util.Arrays.fill(USED, false);
	}

	/** The kind of {@code id}'s last hurt ({@link #HIT} for one no damage event told of). */
	public static int kind(int id) {
		int i = slot(id);
		return USED[i] && IDS[i] == id ? KIND[i] : HIT;
	}

	/**
	 * The fade step of {@code id}'s tint at its tick {@code tick} plus {@code partial}, or {@link #NONE} for no tint.
	 * {@code hurtTicks} is Minecraft's own hurt countdown (above 0 while it flashes), for a hurt no damage event told of;
	 * {@code dying} whether its death animation plays.
	 */
	public static int step(ModuleState s, int id, int tick, float partial, int hurtTicks, int hurtDuration, boolean dying) {
		int time = s.integer(DamageTint.FADE_TIME);
		float elapsed;
		int i = slot(id);
		if (USED[i] && IDS[i] == id && tick - AT[i] >= 0 && tick - AT[i] <= Math.max(time, hurtDuration) + 1) {
			// A hurt the server told of: its own time (Minecraft's countdown no longer decides, so a short tint ends early).
			elapsed = tick - AT[i] + partial;
		} else if (hurtTicks > 0) {
			// Hurt without a damage event (an older server, a missed packet): Minecraft's own countdown, in our time.
			elapsed = (hurtDuration - hurtTicks + partial) * time / (float) Math.max(1, hurtDuration);
		} else {
			elapsed = Float.NaN;
		}
		if (dying) {
			int mode = s.option(DamageTint.DYING);
			if (mode == 2) {
				return NONE;
			}
			if (mode == 0) {
				return 0;
			}
		}
		if (Float.isNaN(elapsed) || elapsed >= time) {
			return NONE;
		}
		if (!s.bool(DamageTint.FADE)) {
			return 0;
		}
		return Math.max(0, Math.min(STEPS - 1, (int) (elapsed / time * STEPS)));
	}

	/** How much of the tint colour shows at fade step {@code step} (0..1). */
	public static float strength(ModuleState s, int step) {
		float opacity = s.integer(DamageTint.ENTITY_OPACITY) / 100.0F;
		// Eased: strong at first, then away (as a flash looks).
		float t = step / (float) STEPS;
		return opacity * (1 - t * t * (3 - 2 * t));
	}

	/** The RGB colour for {@code kind}. */
	public static int rgb(ModuleState s, int kind) {
		if (s.bool(DamageTint.PER_TYPE) && kind >= 0 && kind < KINDS) {
			return s.rgb(DamageTint.TYPE_COLORS.get(kind));
		}
		return s.rgb(DamageTint.ENTITY_COLOR);
	}

	/**
	 * The overlay texture's pixel (ARGB) for {@code kind} at fade step {@code step}: the colour, with an alpha of how much of the
	 * entity's own colour stays (Minecraft's overlay mixes that way).
	 */
	public static int pixel(ModuleState s, int kind, int step) {
		int keep = Math.round(255 * (1 - strength(s, step)));
		return Math.max(0, Math.min(255, keep)) << 24 | rgb(s, kind);
	}

	/** A number that changes whenever the overlay texture's pixels would. */
	public static long look(ModuleState s) {
		long h = s.integer(DamageTint.ENTITY_OPACITY);
		h = h * 31 + (s.bool(DamageTint.PER_TYPE) ? 1 : 0);
		h = h * 31 + s.rgb(DamageTint.ENTITY_COLOR);
		for (int k = 0; k < KINDS; k++) {
			h = h * 31 + s.rgb(DamageTint.TYPE_COLORS.get(k));
		}
		return h;
	}
}

package com.flintclient.client.control.feature;

import com.flintclient.client.cosmetics.CosmeticKind;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;

/**
 * Essential's cosmetic slots a Flint item takes over. Essential (the "essential" mod, read from its 1.5.2 jars for 26.3, 26.2,
 * 26.1.2, 1.21.11, 1.21.10, 1.21.1 and 1.19.2) works out, once a tick per player, the cosmetics that player shows from a map of
 * slot to item ({@code gg.essential.cosmetics.PlayerWearableManager.updateCosmetics}): its cape (put in the player's skin, or no
 * cape at all for its "cape off" item), the cape's glowing layer, and its 3D models. A player who shows a Flint item in a slot has
 * Essential's item for that slot (and the slots that sit in the same place on the body) left out of that map, so only Flint's is
 * drawn there; every other Essential item, and every player without a Flint item, stays exactly as Essential has it. Pure Java.
 */
public final class EssentialSlots {
	/** The Flint Store cape (not a {@link CosmeticKind}: it is the cape in the player's skin). */
	public static final int CAPE = CosmeticKind.WORN.length;

	private EssentialSlots() {
	}

	/**
	 * The Flint item that takes Essential's slot {@code slot} (its id: CAPE, WINGS, HAT…): {@link #CAPE}, a
	 * {@link CosmeticKind#WORN} index, or -1 for a slot Flint leaves to Essential (its face items, ears, tails, shoes, trousers,
	 * whole-body items, emotes and the nametag icon).
	 */
	public static int flintItemFor(@Nullable String slot) {
		if (slot == null) {
			return -1;
		}
		return switch (slot) {
			case "CAPE" -> CAPE;
			// on the back, where Flint's wings are
			case "WINGS", "BACK" -> worn(CosmeticKind.WINGS);
			case "HAT", "HEAD" -> worn(CosmeticKind.HEADWEAR);
			case "TOP", "SUITS" -> worn(CosmeticKind.BODYWEAR);
			// Flint's pet sits on the right shoulder
			case "PET", "SHOULDERS" -> worn(CosmeticKind.PET);
			case "EFFECT" -> worn(CosmeticKind.AURA);
			case "ARMS" -> worn(CosmeticKind.GLOVES);
			default -> -1;
		};
	}

	private static int worn(CosmeticKind kind) {
		for (int i = 0; i < CosmeticKind.WORN.length; i++) {
			if (CosmeticKind.WORN[i] == kind) {
				return i;
			}
		}
		return -1;
	}

	/**
	 * The id of one of Essential's slot keys: Essential's {@code CosmeticSlot} is a Kotlin data class of one {@code id}, whose
	 * {@code toString} is {@code CosmeticSlot(id=CAPE)}; read from that, so nothing here links against Essential. Null for a key
	 * of any other shape.
	 */
	public static @Nullable String slotId(@Nullable Object key) {
		if (key == null) {
			return null;
		}
		if (key instanceof String s) {
			return s;
		}
		String text = key.toString();
		int open = text.indexOf("(id=");
		if (open < 0 || !text.endsWith(")")) {
			return null;
		}
		return text.substring(open + 4, text.length() - 1);
	}

	/**
	 * {@code cosmetics} (Essential's slot-to-item map for one player) without the slots whose Flint item {@code flintShows}; the
	 * same map when nothing goes, so Essential sees no change (and does no work) from one tick to the next.
	 */
	public static <K, V> Map<K, V> without(Map<K, V> cosmetics, Predicate<Integer> flintShows) {
		int shown = 0;
		int asked = 0;
		boolean any = false;
		for (K key : cosmetics.keySet()) {
			int item = flintItemFor(slotId(key));
			if (item < 0 || item >= 32) {
				continue;
			}
			int bit = 1 << item;
			if ((asked & bit) == 0) {
				asked |= bit;
				if (flintShows.test(item)) {
					shown |= bit;
				}
			}
			any |= (shown & bit) != 0;
		}
		if (!any) {
			return cosmetics;
		}
		Map<K, V> kept = new LinkedHashMap<>();
		for (Map.Entry<K, V> e : cosmetics.entrySet()) {
			int item = flintItemFor(slotId(e.getKey()));
			if (item < 0 || item >= 32 || (shown & (1 << item)) == 0) {
				kept.put(e.getKey(), e.getValue());
			}
		}
		return kept;
	}
}

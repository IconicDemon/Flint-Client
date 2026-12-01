package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.MoreMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;

/**
 * Item Despawn on 1.8.9, the shared module's backend, as on every line: a dropped item flashes (is left out every other few
 * ticks) for its last "Flash from" seconds of the item lifetime, faster towards the end with Dynamic flash rate. Counted from when
 * this game first saw the item (its age on this side). ItemEntityRendererMixin asks before drawing each item.
 */
public final class ItemDespawn extends Module {
	public final Setting.Int lifetime = integer(MoreMods.ItemDespawn.LIFETIME);
	public final Setting.Int flashFrom = integer(MoreMods.ItemDespawn.FLASH_FROM);
	public final Setting.Int rate = integer(MoreMods.ItemDespawn.RATE);
	public final Setting.Bool dynamic = bool(MoreMods.ItemDespawn.DYNAMIC);
	public final Setting.Int minRate = integer(MoreMods.ItemDespawn.MIN_RATE);

	public ItemDespawn() {
		super(MoreMods.ItemDespawn.ID, "itemdespawn");
	}

	/** Whether an item {@code ageTicks} old is left out this frame (false when the mod is off). */
	public boolean hidden(int ageTicks) {
		return enabled() && hidden(ageTicks, lifetime.value(), flashFrom.value(), rate.value(), dynamic.on(), minRate.value());
	}

	/** The shared rule (26.x's {@code Mc263MoreMods.despawnHidden}). */
	public static boolean hidden(int ageTicks, int lifetimeSeconds, int flashFromSeconds, int rateTicks, boolean dynamic, int minRateTicks) {
		int left = lifetimeSeconds * 20 - ageTicks;
		int window = flashFromSeconds * 20;
		if (left > window || left <= 0) {
			return false;
		}
		int rate = rateTicks;
		if (dynamic) {
			float k = left / (float) window;
			rate = Math.max(1, Math.round(minRateTicks + (rateTicks - minRateTicks) * k));
		}
		return ageTicks / Math.max(1, rate) % 2 == 1;
	}
}

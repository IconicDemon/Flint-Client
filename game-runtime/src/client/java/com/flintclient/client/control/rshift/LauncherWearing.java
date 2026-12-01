package com.flintclient.client.control.rshift;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.feature.CapeChoices;
import com.flintclient.client.control.feature.ModelPicks;
import com.flintclient.client.control.feature.StoreCapes;
import com.flintclient.client.control.store.StoreHandoff;
import com.flintclient.client.module.social.SocialLink.Item;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * An equip made in the launcher, on you at once: the launcher's handoff {@code wearing} ({@link StoreHandoff.Wearing}), set while
 * its {@code PUT /me/equipped/} is on its way. A cape goes to the Store capes as the Cosmetics window's own Equip does (its
 * picture and animation from {@link CosmeticShelf}: the very texture, already playing, in the same tick); a 3D slot to
 * {@link ModelPicks}. It stays over the public lookup for that slot while {@code wearing} is there; once the launcher clears it,
 * the pick is released and the next answer (asked at once) is the truth: kept when the Store took it, rolled back when it
 * refused. A {@code wearing} for another player, or an item this game hasn't the list or picture of, waits for that answer
 * instead. Every line's Store capes call {@link #handoff} each time they read the handoff. Game thread.
 */
public final class LauncherWearing {
	private static StoreHandoff.@Nullable Wearing applied;
	/** The cape pick made for {@link #applied}, if any: its player and serial. */
	private static @Nullable UUID capeFor;
	private static long capeSerial;

	private LauncherWearing() {
	}

	/** The handoff was read: {@code wearing} as it says now (null: none), {@code self} the player this game is. */
	public static void handoff(@Nullable StoreCapes<?> capes, StoreHandoff.@Nullable Wearing wearing, @Nullable UUID self) {
		if (Objects.equals(wearing, applied)) {
			return;
		}
		StoreHandoff.Wearing before = applied;
		applied = wearing;
		if (before != null) {
			if ("cape".equals(before.slot()) && capeFor != null) {
				CapeChoices.released(capeFor, capeSerial);
				capeFor = null;
			} else if (!"cape".equals(before.slot())) {
				// Only an answer to a lookup sent from now on ends it: one already on its way may predate the equip.
				ModelPicks.release(before.player(), before.slot(), capes == null ? Integer.MIN_VALUE : capes.lookups());
			}
		}
		if (wearing == null || !wearing.player().equals(self)) {
			return;
		}
		String id = wearing.cosmeticId();
		if ("cape".equals(wearing.slot())) {
			CosmeticShelf shelf = CosmeticShelf.get();
			Item item = id == null ? null : shelf.ownedItem(id);
			CosmeticShelf.CapeArt art = item == null ? null : shelf.capeArt(item);
			if (id != null && art == null) {
				FlintLog.LOGGER.info("Flint Store capes: the launcher equipped a cape this game has no picture of yet; it shows with the Store's answer");
				return;
			}
			capeSerial = art == null ? CapeChoices.choose(wearing.player(), null, null)
				: CapeChoices.choose(wearing.player(), art.sha256(), art.image(), shelf.animation(item));
			capeFor = wearing.player();
			if (capes != null) {
				// Taken now: on you this tick.
				capes.upload(1);
			}
		} else {
			Item item = id == null ? null : CosmeticShelf.get().ownedItem(id);
			if (id != null && item == null) {
				return;
			}
			ModelPicks.pick(wearing.player(), wearing.slot(), item);
		}
	}
}

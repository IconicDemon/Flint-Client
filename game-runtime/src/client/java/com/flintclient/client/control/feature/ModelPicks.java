package com.flintclient.client.control.feature;

import com.flintclient.client.module.social.SocialLink.Item;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * What the player just put on (or took off) in a 3D slot (wings, hats, auras, pets, shields, gloves) while the Store hasn't
 * answered yet: the launcher's handoff {@code wearing} ({@code control/rshift/LauncherWearing}). The 3D cosmetics renderer
 * ({@code cosmetics/ModelCosmetics}) shows it over the Store's answer for that slot, at once; once released, the next answer
 * for that player stands. Platform-free; written and read on the game's thread.
 */
public final class ModelPicks {
	/**
	 * {@code item} null: the slot taken off. {@code released}: the next answer for {@code player} to a lookup numbered above
	 * {@code releasedAfter} ends it (one already on its way when the pick was released may predate the equip).
	 */
	public record Pick(UUID player, String slot, @Nullable Item item, boolean released, int releasedAfter) {
	}

	private static List<Pick> picks = List.of();
	private static int version;

	private ModelPicks() {
	}

	/** {@code player} wears {@code item} (null: nothing) in {@code slot} from now on, over the Store's answer. */
	public static void pick(UUID player, String slot, @Nullable Item item) {
		List<Pick> next = new ArrayList<>();
		for (Pick p : picks) {
			if (!(p.player().equals(player) && p.slot().equals(slot))) {
				next.add(p);
			}
		}
		next.add(new Pick(player, slot, item, false, 0));
		picks = List.copyOf(next);
		version++;
	}

	/** The pick in {@code slot} is over: it stays until the next answer for {@code player}, which then stands. */
	public static void release(UUID player, String slot) {
		release(player, slot, Integer.MIN_VALUE);
	}

	/**
	 * The pick in {@code slot} is over, {@code lookups} lookups having been sent so far: it stays until the answer for {@code
	 * player} to a later lookup, which then stands (an answer to one sent before may say what was worn before the equip).
	 */
	public static void release(UUID player, String slot, int lookups) {
		List<Pick> next = new ArrayList<>();
		for (Pick p : picks) {
			next.add(p.player().equals(player) && p.slot().equals(slot) ? new Pick(player, slot, p.item(), true, lookups) : p);
		}
		picks = List.copyOf(next);
		version++;
	}

	/** An answer for {@code player} came: their released picks go. */
	public static void answered(UUID player) {
		answered(player, Integer.MAX_VALUE);
	}

	/** The answer to lookup number {@code serial} for {@code player} came: their picks released before it was sent go. */
	public static void answered(UUID player, int serial) {
		List<Pick> next = new ArrayList<>();
		for (Pick p : picks) {
			if (!(p.released() && p.player().equals(player) && serial > p.releasedAfter())) {
				next.add(p);
			}
		}
		if (next.size() != picks.size()) {
			picks = List.copyOf(next);
			version++;
		}
	}

	public static List<Pick> picks() {
		return picks;
	}

	/** Moves with every change (a renderer reads {@link #picks} again only then). */
	public static int version() {
		return version;
	}

	/** Forgets every pick (tests). */
	static void clear() {
		picks = List.of();
		version++;
	}
}

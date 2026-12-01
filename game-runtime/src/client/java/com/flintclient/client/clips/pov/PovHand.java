package com.flintclient.client.clips.pov;

import java.util.function.ToDoubleFunction;

/**
 * The watched player's first-person hand height, stepped once per recorded tick with vanilla's own rule
 * (ItemInHandRenderer.tick): the main hand eases toward the cube of the attack strength (0 right after a click, back to 1
 * as the cooldown refills, the post-1.9 dip) and down to 0 while a new item is swapped in; the off hand toward 1, or 0 on a
 * swap; at most 0.4 a tick. Shown at the replay's own moment inside its tick, never the live game's partial tick, so the
 * hand moves smoothly and only forward. Platform-free; the line's viewer writes the values into the hand renderer.
 */
public final class PovHand {
	private float mainO = 1;
	private float main = 1;
	private float offO = 1;
	private float off = 1;
	private int at = -1;
	private String actor;

	/** Steps to tick {@code to} for an actor; {@code delayTicks} gives an encoded main-hand item's attack cooldown, ticks. */
	public void advance(PovTimeline.Actor a, int to, ToDoubleFunction<String> delayTicks, java.util.function.BiPredicate<String, String> sameItem) {
		if (to < 0) {
			return;
		}
		if (!a.key.equals(actor)) {
			actor = a.key;
			at = -1;
		}
		if (to == at) {
			return;
		}
		if (at >= 0 && to > at && to - at <= 4) {
			for (int t = at + 1; t <= to; t++) {
				step(a, t, delayTicks, sameItem);
			}
		} else {
			mainO = main = offO = off = 1;
			for (int t = Math.max(1, to - 30); t <= to; t++) {
				step(a, t, delayTicks, sameItem);
			}
		}
		at = to;
	}

	private void step(PovTimeline.Actor a, int t, ToDoubleFunction<String> delayTicks, java.util.function.BiPredicate<String, String> sameItem) {
		String item = a.item(t, PovTimeline.MAINHAND);
		// The same item with new data (a sword losing durability on every hit, as the server re-sends another player's
		// equipment) is no swap: only a different item dips the hand (it dropped after every hit in an opponent's POV).
		boolean sameMain = t < 1 || sameItem.test(item, a.item(t - 1, PovTimeline.MAINHAND));
		boolean sameOff = t < 1 || sameItem.test(a.item(t, PovTimeline.OFFHAND), a.item(t - 1, PovTimeline.OFFHAND));
		int since = PovTimeline.ticksSinceSwing(a, t);
		double delay = Math.max(1, delayTicks.applyAsDouble(item));
		float f = since < 0 ? 1F : (float) Math.max(0, Math.min(1, (since + 1) / delay));
		mainO = main;
		offO = off;
		main += clamp((sameMain ? f * f * f : 0F) - main);
		off += clamp((sameOff ? 1F : 0F) - off);
	}

	private static float clamp(float d) {
		return Math.max(-0.4F, Math.min(0.4F, d));
	}

	/** The main hand's height at the replay's moment {@code f} (0..1) inside the current tick. */
	public float main(float f) {
		return mainO + (main - mainO) * f;
	}

	public float off(float f) {
		return offO + (off - offO) * f;
	}

	/**
	 * Vanilla's attack speed for an item (attacks a second; the cooldown is 20 / speed ticks), by its id path: what a server
	 * gives these items unless it changes their attributes. Anything else attacks at the empty hand's 4.
	 */
	public static double attackSpeed(String path) {
		if (path == null || path.isEmpty()) {
			return 4.0;
		}
		if (path.endsWith("_sword")) {
			return 1.6;
		}
		if (path.endsWith("_axe")) {
			return path.startsWith("iron") ? 0.9 : path.startsWith("diamond") || path.startsWith("netherite") ? 1.0 : 0.8;
		}
		if (path.endsWith("_pickaxe")) {
			return 1.2;
		}
		if (path.endsWith("_shovel")) {
			return 1.0;
		}
		if (path.endsWith("_hoe")) {
			return path.startsWith("stone") ? 2.0 : path.startsWith("iron") ? 3.0
				: path.startsWith("diamond") || path.startsWith("netherite") ? 4.0 : 1.0;
		}
		if (path.equals("trident")) {
			return 1.1;
		}
		if (path.equals("mace")) {
			return 0.6;
		}
		return 4.0;
	}
}

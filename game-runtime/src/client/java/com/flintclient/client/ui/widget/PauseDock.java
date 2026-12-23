package com.flintclient.client.ui.widget;

import org.jspecify.annotations.Nullable;

/**
 * Where the pause menu's dock ({@link PauseStrip}: Switch world, Screenshots, Flint menu) goes, and how much of the game's own
 * HUD it keeps clear of. Pure geometry, no game: the rules are tested at any window size and GUI scale.
 *
 * <p>The HUD stays drawn under the pause menu on every line (the pause menu stays Minecraft's own), so the dock sits above it:
 * above the hotbar, and in survival or adventure above the hearts, armor, food, air and experience rows too. The HUD is given
 * in GUI units ({@link HudBand}: how far up from the window's bottom edge it reaches, and half the hotbar row's width about the
 * centre), so it follows the player's GUI scale; the dock is laid out in menu units, {@code toMenu} menu units to a GUI unit.
 * The HUD is kept as the shape the game draws: the hotbar's row (with the off-hand slot beside it), and over it the rows no
 * wider than the hotbar itself.
 *
 * <p>Where the centre has no room (a short window at a large GUI scale), the dock goes, in order: a little closer to the HUD,
 * a bottom corner beside the HUD, a corner beside the rows over the hotbar (above the off-hand slot), a corner above it all
 * (each first with the HUD's whole gap on every side, then with the least); then without Switch world, then without
 * Screenshots; else it hides. It never meets one of the menu's buttons or the HUD.
 */
public final class PauseDock {
	// ---------- the game's HUD, in GUI units (the same on every line) ----------

	/** The hotbar: 22 GUI units tall, its selected slot's frame one more above it. */
	public static final int HOTBAR = 23;
	/** The experience bar, or a horse's jump bar: its top edge 29 units up. */
	public static final int BAR = 29;
	/** The first row of hearts (and food, on the right): its top edge 39 units up. */
	public static final int HEARTS = 39;
	/** A row above another one: armor over the hearts, air over the food, a mount's next ten hearts. */
	public static final int ROW = 10;
	/** Half the hotbar's width about the window's centre (and the rows over it). */
	public static final int HALF = 91;
	/** And with the off-hand slot beside it (29 wide, on either side; 1.9 and later). */
	public static final int HALF_OFFHAND = HALF + 29;

	/**
	 * The game's HUD under the pause menu, in GUI units: how far up from the window's bottom edge it reaches ({@code band}, 0 for
	 * none) and half the hotbar row's width about the window's centre ({@code half}: {@link #HALF}, or {@link #HALF_OFFHAND} with
	 * the off-hand slot). The rows over the hotbar are never wider than the hotbar itself ({@link #HALF}).
	 */
	public record HudBand(int band, int half) {
		/** No HUD (spectator, no player). */
		public static final HudBand NONE = new HudBand(0, 0);
		/** One row of hearts with armor over it, the off-hand slot beside the hotbar: for when the game can't be asked. */
		public static final HudBand SURVIVAL = new HudBand(HEARTS + ROW, HALF_OFFHAND);
	}

	// ---------- the dock, in menu units ----------

	/** Inside the dock around the items, and between items. */
	static final float PAD = 4;
	static final float GAP = 2;
	/** A dock item: the latest screenshot's picture sets its height. */
	static final float THUMB_H = 20;
	static final float ITEM_H = THUMB_H + 4;
	static final float DOCK_H = ITEM_H + 2 * PAD;
	/** From the window's bottom and from its sides, and kept clear of any other button. */
	static final float BOTTOM = 12;
	static final float EDGE = 8;
	static final float CLEAR = 4;
	/** Above the HUD: the gap the dock keeps (12 px at 1080p), and the least it may come to where the menu leaves no more room. */
	static final float HUD_GAP = 6;
	static final float HUD_GAP_MIN = 2;

	/** The dock's items in order, and the order they leave in without room (Switch world, then Screenshots). */
	static final int SWITCH_WORLD = 0;
	static final int SCREENSHOTS = 1;
	static final int FLINT_MENU = 2;
	private static final int[] DROP = {SWITCH_WORLD, SCREENSHOTS};

	private PauseDock() {
	}

	/** Where the dock goes: its box in menu units ({@link #DOCK_H} tall), and which of the items show (by index). */
	record Spot(float x, float y, float w, boolean[] shown) {
		float h() {
			return DOCK_H;
		}
	}

	/**
	 * The dock's spot in a window {@code width} × {@code height} menu units, or null when it has no room at all.
	 *
	 * @param toMenu menu units to a GUI unit (the player's GUI scale over the menu's)
	 * @param hud the game's HUD under the menu ({@link HudBand#NONE} for none)
	 * @param widths each item's width (menu units, in the order {@link #SWITCH_WORLD}, {@link #SCREENSHOTS}, {@link #FLINT_MENU});
	 *     {@code present[i]} false where the strip doesn't offer it
	 * @param others the menu's other buttons, {x, y, w, h} each in GUI units
	 */
	static @Nullable Spot spot(float width, float height, float toMenu, HudBand hud, float[] widths, boolean[] present, int[][] others) {
		boolean[] shown = present.clone();
		float[][] boxes = hudBoxes(width, height, toMenu, hud);
		float bottom = height - BOTTOM - DOCK_H;
		float hudTop = height;
		for (float[] box : boxes) {
			hudTop = Math.min(hudTop, box[1]);
		}
		float rowTop = boxes.length > 0 ? boxes[0][1] : height;
		float hug = Math.min(bottom, hudTop - HUD_GAP - DOCK_H);
		float tight = Math.min(bottom, hudTop - HUD_GAP_MIN - DOCK_H);
		// Above the hotbar's row (the off-hand slot), beside the rows over it.
		float low = Math.min(bottom, rowTop - HUD_GAP - DOCK_H);
		for (int dropped = 0; dropped <= DROP.length; dropped++) {
			if (dropped > 0) {
				shown[DROP[dropped - 1]] = false;
			}
			float barW = 2 * PAD;
			int count = 0;
			for (int k = 0; k < shown.length; k++) {
				if (shown[k]) {
					barW += (count > 0 ? GAP : 0) + widths[k];
					count++;
				}
			}
			if (count == 0 || barW > width - 2 * EDGE) {
				continue;
			}
			float centre = (width - barW) / 2.0F;
			float left = EDGE;
			float right = width - EDGE - barW;
			// The centre above the HUD, then closer to it. Else a corner, first with the HUD's whole gap on every side: at the
			// bottom beside the HUD, beside the rows over the hotbar (above the off-hand slot), above it all; then with the least.
			float[][] tries = {{centre, hug, HUD_GAP_MIN}, {centre, tight, HUD_GAP_MIN},
				{left, bottom, HUD_GAP}, {right, bottom, HUD_GAP}, {left, low, HUD_GAP}, {right, low, HUD_GAP}, {left, hug, HUD_GAP},
				{right, hug, HUD_GAP},
				{left, bottom, HUD_GAP_MIN}, {right, bottom, HUD_GAP_MIN}, {left, low, HUD_GAP_MIN}, {right, low, HUD_GAP_MIN},
				{left, hug, HUD_GAP_MIN}, {right, hug, HUD_GAP_MIN}, {left, tight, HUD_GAP_MIN}, {right, tight, HUD_GAP_MIN}};
			for (float[] at : tries) {
				// (A hair under the gap, so a spot set exactly that far from the HUD still counts as clear of it.)
				if (clear(at[0], at[1], barW, DOCK_H, toMenu, others) && !meetsHud(at[0], at[1], barW, DOCK_H, boxes, at[2] - 0.01F)) {
					return new Spot(at[0], at[1], barW, shown.clone());
				}
			}
		}
		return null;
	}

	/**
	 * The game's HUD at the bottom centre as boxes in menu units ({x, y, w, h} each): first the hotbar's row (with the off-hand
	 * slot beside it), then the rows over it (no wider than the hotbar) where there are any; none without a HUD.
	 */
	static float[][] hudBoxes(float width, float height, float toMenu, HudBand hud) {
		if (hud.band() <= 0 || hud.half() <= 0) {
			return new float[0][];
		}
		float rowH = Math.min(hud.band(), HOTBAR) * toMenu;
		float half = hud.half() * toMenu;
		float[] row = {width / 2.0F - half, height - rowH, 2 * half, rowH};
		if (hud.band() <= HOTBAR) {
			return new float[][] {row};
		}
		float upper = Math.min(hud.half(), HALF) * toMenu;
		float h = hud.band() * toMenu;
		return new float[][] {row, {width / 2.0F - upper, height - h, 2 * upper, h}};
	}

	/** Whether the box (menu units) comes within {@code margin} of any of the HUD's boxes ({@link #hudBoxes}). */
	static boolean meetsHud(float x, float y, float w, float h, float[][] hud, float margin) {
		for (float[] box : hud) {
			if (meets(x, y, w, h, box, margin)) {
				return true;
			}
		}
		return false;
	}

	/** True when the box (menu units) and its {@link #CLEAR} margin meet none of {@code others} (GUI units), and starts in the window. */
	static boolean clear(float x, float y, float w, float h, float toMenu, int[][] others) {
		if (y < 0 || x < 0) {
			return false;
		}
		for (int[] box : others) {
			if (box == null || box.length < 4 || box[2] <= 0 || box[3] <= 0) {
				continue;
			}
			float bx = box[0] * toMenu;
			float by = box[1] * toMenu;
			float bw = box[2] * toMenu;
			float bh = box[3] * toMenu;
			if (x - CLEAR < bx + bw && bx < x + w + CLEAR && y - CLEAR < by + bh && by < y + h + CLEAR) {
				return false;
			}
		}
		return true;
	}

	/** Whether the box (menu units) comes within {@code margin} of {@code other} ({x, y, w, h} in menu units; null meets nothing). */
	static boolean meets(float x, float y, float w, float h, float @Nullable [] other, float margin) {
		return other != null && x - margin < other[0] + other[2] && other[0] < x + w + margin && y - margin < other[1] + other[3]
			&& other[1] < y + h + margin;
	}

	// ---------- the HUD's band ----------

	/**
	 * The HUD in creative: the hotbar, and a horse's jump bar while riding one ({@code riding}; any mount counts, the bar being
	 * drawn for those that jump). {@code offhand}: the off-hand slot shows beside the hotbar.
	 */
	public static HudBand creative(boolean riding, boolean offhand) {
		return new HudBand(riding ? BAR : HOTBAR, offhand ? HALF_OFFHAND : HALF);
	}

	/**
	 * The HUD in survival or adventure, by Minecraft's own rule for its rows (the same from 1.8.9 to 26.x): a row of hearts per
	 * 20 health (with absorption), drawn closer together from the third row on; armor over the hearts when there is any; food on
	 * the right, or a mount's hearts ten to a row; air over those while it shows (1.8.9 draws it level with the armor, later
	 * lines over the food: the higher of the two is kept); the experience bar and the hotbar under it all.
	 *
	 * @param maxHealth the player's most health (20 for ten hearts)
	 * @param absorption its absorption on top
	 * @param armor its armor points (0: no armor row)
	 * @param air whether the air row shows (under water, or air not yet back to full)
	 * @param mountHearts the hearts of the mount ridden ({@link #mountHearts}), 0 on foot
	 * @param offhand whether the off-hand slot shows beside the hotbar
	 */
	public static HudBand survival(float maxHealth, float absorption, int armor, boolean air, int mountHearts, boolean offhand) {
		float health = Float.isFinite(maxHealth) && maxHealth > 0 ? maxHealth : 20;
		float extra = Float.isFinite(absorption) && absorption > 0 ? (float) Math.ceil(absorption) : 0;
		int rows = Math.max(1, (int) Math.ceil((health + extra) / 2.0F / 10.0F));
		int spacing = Math.max(10 - (rows - 2), 3);
		int hearts = HEARTS + (rows - 1) * spacing;
		int left = armor > 0 ? hearts + ROW : hearts;
		int mountRows = mountHearts > 0 ? (int) Math.ceil(mountHearts / 10.0) : 1;
		int right = HEARTS + (mountRows - 1) * ROW;
		if (air) {
			right = Math.max(right, hearts) + ROW;
		}
		return new HudBand(Math.max(BAR, Math.max(left, right)), offhand ? HALF_OFFHAND : HALF);
	}

	/** A mount's hearts as the HUD shows them: half its most health, at most 30 (three rows). */
	public static int mountHearts(float maxHealth) {
		if (!Float.isFinite(maxHealth) || maxHealth <= 0) {
			return 0;
		}
		return Math.min(30, (int) (maxHealth + 0.5F) / 2);
	}
}

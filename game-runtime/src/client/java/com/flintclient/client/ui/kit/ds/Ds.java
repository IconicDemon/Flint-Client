package com.flintclient.client.ui.kit.ds;

/**
 * The 1.0.9 kit's size tokens in UI units: the 8 px grid (constants named after the design px at GUI scale 2, so a "24" in a
 * design is {@link #S24}), control and row heights, icon sizes and the picked direction's radii. Screens use these and nothing
 * else for spacing, so every gap lands on the grid.
 */
public final class Ds {
	/** The glass panel's corner radius ({@link DsTheme#glass}): 12 px at 1080p. */
	public static final float R_GLASS = 6;
	public static final float S4 = 2;
	public static final float S8 = 4;
	public static final float S12 = 6;
	public static final float S16 = 8;
	public static final float S20 = 10;
	public static final float S24 = 12;
	public static final float S32 = 16;
	public static final float S40 = 20;
	public static final float S48 = 24;
	public static final float S64 = 32;

	/**
	 * Control heights at 1080p: small 44 px, default 52 px, large 64 px. They grew with the 12-20 type ramp (body 7.5 -> 10 units),
	 * each keeping direction A's padding to text ratio (a 40 px control around a 22 px line is now 52 around 29).
	 */
	public static final float H_SM = 22;
	public static final float H_MD = 26;
	public static final float H_LG = 32;
	/** A settings row without (72 px) and with (84 px) a description line: the label, the description, A's padding ratio. */
	public static final float ROW = 36;
	public static final float ROW_DESC = 42;
	/** Icon sizes: beside body text (16 px), in buttons and rows (24 px), in wells (32 px). */
	public static final float ICON_SM = 8;
	public static final float ICON_MD = 12;
	public static final float ICON_LG = 16;
	/** Direction A's five icon sizes by their design px: 16 inside controls, 20 in buttons, tabs and nav, 24 in 48 px slots, 28 and 32 in mod tiles and page headers. */
	public static final float ICON_16 = 8;
	public static final float ICON_20 = 10;
	public static final float ICON_24 = 12;
	public static final float ICON_28 = 14;
	public static final float ICON_32 = 16;
	/** The page margin (32 px), the settings content column (960 px), the side column (256 px). */
	public static final float PAGE_MARGIN = 16;
	public static final float CONTENT_W = 480;
	public static final float SIDE_W = 128;
	/** A fully round end (switches, pills, chips). */
	public static final float PILL = 999;
	/** The keyboard focus ring: 2 px out from the control, 2 px wide. */
	public static final float FOCUS_GAP = 1;
	public static final float FOCUS_WIDTH = 1;

	private static DsDirection direction = DsDirection.ACTIVITY;

	private Ds() {
	}

	/** The picked design direction's shapes. */
	public static DsDirection direction() {
		return direction;
	}

	/** Makes {@code value} the direction (the lead's pick; the gallery can preview the others). */
	public static void useDirection(DsDirection value) {
		if (value != null) {
			direction = value;
		}
	}

	public static float rTag() {
		return direction.radiusTag();
	}

	public static float rControl() {
		return direction.radiusControl();
	}

	public static float rCard() {
		return direction.radiusCard();
	}

	public static float rPanel() {
		return direction.radiusPanel();
	}
}

package com.flintclient.client.ui.kit.ds;

/**
 * The three 1.0.9 design directions' shape tokens (radii and how a button presses), in UI units (1 unit = 2 design px at GUI
 * scale 2). The picked one is {@link Ds#direction()}: the one place a different pick changes every screen. Colours never differ
 * by direction (they are the theme's).
 *
 * @param radiusTag      tags, key caps, badges
 * @param radiusControl  buttons, fields, dropdowns, nav items, segmented tracks
 * @param radiusCard     cards, wells, menus, popovers, toasts
 * @param radiusPanel    dialogs, sheets, the window
 * @param buttonDepth    the darker bottom edge under filled buttons that collapses when pressed (0: none)
 * @param pressScale     a pressed control's scale (1: none)
 */
public record DsDirection(String name, float radiusTag, float radiusControl, float radiusCard, float radiusPanel, float buttonDepth,
	float pressScale) {
	/**
	 * A "Activity" (the lead's pick, 12-20 2:10 AM): full-screen pages under one top bar; 6 px tags, 8 px controls and 12 px cards
	 * (as the app), 16 px dialogs and sheets, a 3 px bottom depth under filled buttons that collapses when pressed.
	 */
	public static final DsDirection ACTIVITY = new DsDirection("A", 3, 4, 6, 8, 0, 0.98F);
	/** B "Window": one floating window with a sidebar; 8 px controls, 12 px cards, 16 px window, a 0.97 press. */
	public static final DsDirection WINDOW = new DsDirection("B", 3, 4, 6, 8, 0, 0.97F);
	/** C "Rail + Inspector": 10 px controls, 12 px cards, 16 px panels, a 2 px edge and a 0.97 press. */
	public static final DsDirection RAIL = new DsDirection("C", 3, 5, 6, 8, 1, 0.97F);
}

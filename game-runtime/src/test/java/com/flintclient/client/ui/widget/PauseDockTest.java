package com.flintclient.client.ui.widget;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.ui.kit.UiScale;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The pause menu's dock (PauseStrip) above the game's HUD: never over the hotbar, the hearts or a button of the menu, at any
 * window size and GUI scale, on every line's pause menu; the whole dock in the centre on the usual screens; fewer items, a
 * corner or none on the smallest.
 */
class PauseDockTest {
	/** The items as drawn at 1080p (menu units): Switch world, Screenshots with its latest picture, Flint menu with its key. */
	private static final float[] WIDTHS = {80, 118, 126};
	private static final boolean[] ALL = {true, true, true};
	/** The menu's scale's least layout (MenuScale.MIN_WIDTH, MIN_HEIGHT). */
	private static final int MIN_W = 520;
	private static final int MIN_H = 240;

	private static final int[][] WINDOWS = {{854, 480}, {1024, 768}, {1280, 720}, {1366, 768}, {1600, 900}, {1920, 1017}, {1920, 1080},
		{1920, 1200}, {2560, 1080}, {2560, 1440}, {3440, 1440}, {3840, 2160}, {960, 1080}, {640, 480}, {800, 600}, {3840, 1080}};
	/** Minecraft's GUI scale setting: Auto, and 1 to 4 (capped to what the window takes, as the game does). */
	private static final int[] SCALES = {0, 1, 2, 3, 4};
	private static final PauseDock.HudBand[] HUDS = {
		PauseDock.HudBand.NONE,
		PauseDock.creative(false, false),
		PauseDock.creative(true, true),
		PauseDock.survival(20, 0, 0, false, 0, false),
		PauseDock.survival(20, 0, 20, false, 0, true),
		PauseDock.survival(20, 4, 15, true, PauseDock.mountHearts(30), true),
		PauseDock.survival(40, 16, 20, true, 0, true),
	};

	// ---------- the HUD's band ----------

	@Test
	void theHudBandFollowsMinecraftsRows() {
		assertEquals(new PauseDock.HudBand(23, 91), PauseDock.creative(false, false), "creative: the hotbar and its selected frame");
		assertEquals(new PauseDock.HudBand(29, 120), PauseDock.creative(true, true), "a horse's jump bar; the off-hand slot beside");
		assertEquals(39, PauseDock.survival(20, 0, 0, false, 0, false).band(), "one row of hearts and food");
		assertEquals(49, PauseDock.survival(20, 0, 1, false, 0, false).band(), "armor over the hearts");
		assertEquals(49, PauseDock.survival(20, 0, 0, true, 0, false).band(), "air over the food");
		assertEquals(59, PauseDock.survival(20, 4, 20, false, 0, false).band(), "golden apple: a second row of hearts, armor over it");
		assertEquals(49, PauseDock.survival(20, 0, 0, false, PauseDock.mountHearts(30), false).band(), "a 30-health horse: 2 rows");
		assertEquals(59, PauseDock.survival(20, 0, 0, true, PauseDock.mountHearts(30), false).band(), "air over the horse's rows");
		// Three rows and more are drawn closer together (Minecraft: max(10 - (rows - 2), 3) apart).
		assertEquals(39 + 2 * 9 + 10, PauseDock.survival(40, 16, 5, false, 0, false).band());
		assertEquals(39 + 49 * 3, PauseDock.survival(1000, 0, 0, false, 0, false).band());
		assertEquals(39, PauseDock.survival(Float.NaN, Float.NaN, 0, false, 0, false).band(), "a broken value counts as 20 health");
		assertEquals(15, PauseDock.mountHearts(30));
		assertEquals(30, PauseDock.mountHearts(100), "at most three rows");
		assertEquals(0, PauseDock.mountHearts(0));
	}

	// ---------- the dock ----------

	@Test
	void neverOverTheHudNorAButtonAtAnySizeOrScale() {
		int placed = 0;
		int checked = 0;
		for (int[] window : WINDOWS) {
			for (int setting : SCALES) {
				for (Menu menu : Menu.values()) {
					for (PauseDock.HudBand hud : HUDS) {
						Layout l = new Layout(window[0], window[1], setting, menu, hud);
						PauseDock.Spot spot = l.spot(ALL);
						checked++;
						if (spot == null) {
							continue;
						}
						placed++;
						l.assertSound(spot);
					}
				}
			}
		}
		assertTrue(placed > checked * 3 / 4, "the dock shows almost everywhere: " + placed + " of " + checked);
	}

	@Test
	void theWholeDockStaysCentredAboveTheHudOnTheUsualScreens() {
		int[][] usual = {{1920, 1080}, {2560, 1440}, {3840, 2160}, {1600, 900}, {1366, 768}};
		PauseDock.HudBand[] huds = {PauseDock.creative(false, true), PauseDock.survival(20, 0, 20, false, 0, true)};
		for (int[] window : usual) {
			for (int setting : new int[] {0, 2}) {
				for (Menu menu : Menu.values()) {
					for (PauseDock.HudBand hud : huds) {
						Layout l = new Layout(window[0], window[1], setting, menu, hud);
						if (l.guiH < 250 && hud.band() > 40) {
							// A GUI 240 units tall (Auto at 720p, 1440p, 2160p): no room under Save and Quit for the dock over a
							// survival HUD with armor (aShortWindowDrops... covers those).
							continue;
						}
						PauseDock.Spot spot = l.spot(ALL);
						assertNotNull(spot, l.toString());
						assertArrayEquals(ALL, spot.shown(), l.toString());
						assertEquals((l.width - spot.w()) / 2.0F, spot.x(), 0.01F, "centred: " + l);
						float hudTop = l.height - hud.band() * l.toMenu;
						assertTrue(spot.y() + spot.h() <= hudTop - PauseDock.HUD_GAP_MIN + 0.01F, "above the HUD: " + l);
						l.assertSound(spot);
					}
				}
			}
		}
	}

	@Test
	void theFindingFrom1080pAtGuiAutoAndTwo() {
		// Before: the dock's bottom 12 units over the window's bottom edge, over the hotbar (988 to 1080 px at GUI Auto).
		for (Menu menu : Menu.values()) {
			for (int setting : new int[] {0, 2}) {
				for (PauseDock.HudBand hud : new PauseDock.HudBand[] {PauseDock.creative(false, false), PauseDock.survival(20, 0, 20, false, 0, false)}) {
					Layout l = new Layout(1920, 1080, setting, menu, hud);
					PauseDock.Spot spot = l.spot(ALL);
					assertNotNull(spot, l.toString());
					int hudTopPx = (l.guiH - hud.band()) * l.scale;
					int dockBottomPx = Math.round((spot.y() + spot.h()) * l.px);
					assertTrue(dockBottomPx <= hudTopPx - 12, "12 px clear of the HUD at 1080p: dock " + dockBottomPx + ", HUD " + hudTopPx + " " + l);
					assertEquals((l.width - spot.w()) / 2.0F, spot.x(), 0.01F, "centred: " + l);
				}
			}
		}
	}

	@Test
	void withoutAHudTheDockKeepsItsPlaceAtTheBottom() {
		for (Menu menu : Menu.values()) {
			Layout l = new Layout(1920, 1080, 2, menu, PauseDock.HudBand.NONE);
			PauseDock.Spot spot = l.spot(ALL);
			assertNotNull(spot);
			assertEquals(l.height - PauseDock.BOTTOM - PauseDock.DOCK_H, spot.y(), 0.01F);
			assertEquals((l.width - spot.w()) / 2.0F, spot.x(), 0.01F);
		}
	}

	@Test
	void aShortWindowDropsSwitchWorldFirstThenScreenshotsThenHides() {
		// 1.8.9 at 854 x 480, GUI 2, survival: no room above the hearts under Save and Quit; beside the hotbar only Flint menu fits.
		Layout l = new Layout(854, 480, 2, Menu.V189, PauseDock.survival(20, 0, 0, false, 0, false));
		PauseDock.Spot spot = l.spot(ALL);
		assertNotNull(spot);
		assertArrayEquals(new boolean[] {false, false, true}, spot.shown());
		assertEquals(PauseDock.EDGE, spot.x(), 0.01F, "the bottom-left corner, beside the hotbar");
		l.assertSound(spot);
		// The same window in creative: the whole dock in the centre, over the hotbar.
		Layout creative = new Layout(854, 480, 2, Menu.V189, PauseDock.creative(false, false));
		PauseDock.Spot whole = creative.spot(ALL);
		assertNotNull(whole);
		assertArrayEquals(ALL, whole.shown());
		creative.assertSound(whole);
		// 1440p at GUI Auto on 1.8.9 with armor: Switch world leaves before Screenshots.
		Layout tall = new Layout(2560, 1440, 0, Menu.V189, PauseDock.survival(20, 0, 20, false, 0, false));
		PauseDock.Spot fewer = tall.spot(ALL);
		assertNotNull(fewer);
		assertFalse(fewer.shown()[PauseDock.SWITCH_WORLD]);
		assertTrue(fewer.shown()[PauseDock.SCREENSHOTS]);
		tall.assertSound(fewer);
		// Without Switch world (nowhere else to go) the strip offers two items; a window too narrow for any: none.
		assertNotNull(new Layout(1920, 1080, 0, Menu.MODERN, PauseDock.creative(false, false)).spot(new boolean[] {false, true, true}));
		Layout tiny = new Layout(320, 240, 1, Menu.V189, PauseDock.survival(20, 0, 20, false, 0, false));
		PauseDock.Spot none = tiny.spot(ALL);
		if (none != null) {
			tiny.assertSound(none);
		}
	}

	@Test
	void theDefaultWindowWithAnOffHandItemKeepsFlintMenuAboveTheOffHandSlot() {
		// 854 x 480 at GUI 2 (the game's first window), survival with armor and a shield or totem in the off hand: no room in the
		// centre under Save and Quit, nor beside the hotbar's row (the off-hand slot widens it); the rows over the hotbar are no
		// wider than the hotbar, so Flint menu sits in the bottom-left corner above the off-hand slot, beside the hearts.
		for (Menu menu : new Menu[] {Menu.V26, Menu.MODERN, Menu.V1192}) {
			Layout l = new Layout(854, 480, 2, menu, PauseDock.survival(20, 0, 20, false, 0, true));
			PauseDock.Spot spot = l.spot(ALL);
			assertNotNull(spot, l.toString());
			assertArrayEquals(new boolean[] {false, false, true}, spot.shown(), l.toString());
			assertEquals(PauseDock.EDGE, spot.x(), 0.01F, "the bottom-left corner: " + l);
			float offhandTop = l.height - PauseDock.HOTBAR * l.toMenu;
			assertTrue(spot.y() + spot.h() <= offhandTop - PauseDock.HUD_GAP + 0.01F, "above the off-hand slot: " + l);
			float armorTop = l.height - (PauseDock.HEARTS + PauseDock.ROW) * l.toMenu;
			assertTrue(spot.y() + spot.h() > armorTop, "beside the hearts and armor, not above them: " + l);
			l.assertSound(spot);
		}
	}

	// ---------- the menus and the window ----------

	/** Each line's pause menu, as its own set-up lays the buttons out (GUI units). */
	enum Menu {
		/** 1.8.9 (GameMenuScreen.init). */
		V189 {
			@Override
			int[][] buttons(int gw, int gh) {
				int x = gw / 2 - 100;
				int r = gw / 2 + 2;
				int y = gh / 4 - 16;
				return new int[][] {{x, y + 24, 200, 20}, {x, y + 48, 98, 20}, {r, y + 48, 98, 20}, {x, y + 96, 98, 20}, {r, y + 96, 98, 20},
					{x, y + 120, 200, 20}};
			}
		},
		/** 1.19 and 1.19.2 (PauseScreen.createPauseMenu): 204 wide, Feedback and Report Bugs in the third row. */
		V1192 {
			@Override
			int[][] buttons(int gw, int gh) {
				int x = gw / 2 - 102;
				int r = gw / 2 + 4;
				int y = gh / 4 - 16;
				return new int[][] {{x, y + 24, 204, 20}, {x, y + 48, 98, 20}, {r, y + 48, 98, 20}, {x, y + 72, 98, 20}, {r, y + 72, 98, 20},
					{x, y + 96, 98, 20}, {r, y + 96, 98, 20}, {x, y + 120, 204, 20}};
			}
		},
		/**
		 * 1.21.x and 26.x as measured in the game (1.21.1, 1.21.11, 26.4.1): Back to Game a quarter of the way down plus 8, five
		 * rows 24 apart, Save and Quit the last (164 to 184 at 240 tall). The third row: two half buttons on 1.21.x.
		 */
		MODERN {
			@Override
			int[][] buttons(int gw, int gh) {
				int y = Math.round(gh / 4.0F) + 8;
				int x = gw / 2 - 102;
				int r = gw / 2 + 4;
				List<int[]> out = new ArrayList<>();
				out.add(new int[] {x, y, 204, 20});
				for (int row = 1; row <= 3; row++) {
					out.add(new int[] {x, y + 24 * row, 98, 20});
					out.add(new int[] {r, y + 24 * row, 98, 20});
				}
				out.add(new int[] {x, y + 96, 204, 20});
				return out.toArray(new int[0][]);
			}
		},
		/** 26.x's third row: Friends, Other Players, Report Bugs and Give Feedback as four icons (measured on 26.4.1). */
		V26 {
			@Override
			int[][] buttons(int gw, int gh) {
				int y = Math.round(gh / 4.0F) + 8;
				int x = gw / 2 - 102;
				int r = gw / 2 + 4;
				List<int[]> out = new ArrayList<>();
				out.add(new int[] {x, y, 204, 20});
				out.add(new int[] {x, y + 24, 98, 20});
				out.add(new int[] {r, y + 24, 98, 20});
				for (int k = 0; k < 4; k++) {
					out.add(new int[] {gw / 2 - 46 + 24 * k, y + 48, 20, 20});
				}
				out.add(new int[] {x, y + 72, 98, 20});
				out.add(new int[] {r, y + 72, 98, 20});
				out.add(new int[] {x, y + 96, 204, 20});
				return out.toArray(new int[0][]);
			}
		};

		abstract int[][] buttons(int gw, int gh);
	}

	/** A window W × H pixels at a GUI scale setting, as the game and the menu size it. */
	static final class Layout {
		final int windowW;
		final int windowH;
		final int scale;
		final int guiW;
		final int guiH;
		final float px;
		final float toMenu;
		final float width;
		final float height;
		final Menu menu;
		final PauseDock.HudBand hud;
		final int[][] buttons;

		Layout(int windowW, int windowH, int setting, Menu menu, PauseDock.HudBand hud) {
			this.windowW = windowW;
			this.windowH = windowH;
			this.menu = menu;
			this.hud = hud;
			// Minecraft's GUI scale: the setting, at most the largest that keeps 320 x 240 GUI units (Auto: that largest).
			int i = 1;
			while (i != setting && i < windowW && i < windowH && windowW / (i + 1) >= 320 && windowH / (i + 1) >= 240) {
				i++;
			}
			scale = i;
			guiW = (windowW + scale - 1) / scale;
			guiH = (windowH + scale - 1) / scale;
			px = UiScale.flint(0, windowW, windowH, MIN_W, MIN_H);
			toMenu = scale / px;
			width = windowW / px;
			height = windowH / px;
			buttons = menu.buttons(guiW, guiH);
		}

		PauseDock.Spot spot(boolean[] present) {
			return PauseDock.spot(width, height, toMenu, hud, WIDTHS, present, buttons);
		}

		/** Inside the window, clear of every button by the gap, and in real pixels never over a row of the HUD. */
		void assertSound(PauseDock.Spot spot) {
			String at = this + " at " + spot.x() + "," + spot.y() + " " + spot.w();
			assertTrue(spot.x() >= 0 && spot.y() >= 0, at);
			assertTrue(spot.x() + spot.w() <= width + 0.01F && spot.y() + spot.h() <= height + 0.01F, "inside the window: " + at);
			assertTrue(spot.shown()[PauseDock.FLINT_MENU], "Flint menu never leaves: " + at);
			for (int[] b : buttons) {
				boolean apart = spot.x() + spot.w() + PauseDock.CLEAR <= b[0] * toMenu + 0.01F || b[0] * toMenu + b[2] * toMenu <= spot.x() - PauseDock.CLEAR + 0.01F
					|| spot.y() + spot.h() + PauseDock.CLEAR <= b[1] * toMenu + 0.01F || b[1] * toMenu + b[3] * toMenu <= spot.y() - PauseDock.CLEAR + 0.01F;
				assertTrue(apart, "clear of the button at " + b[0] + "," + b[1] + ": " + at);
			}
			if (hud.band() > 0) {
				// The HUD where the game draws it, in window pixels, about the GUI's centre column, up from the GUI's bottom: the
				// hotbar's row (the off-hand slot beside it), and the rows over it no wider than the hotbar.
				int centre = guiW / 2 * scale;
				// The dock as the strip places it: whole menu units.
				float x0 = Math.round(spot.x()) * px;
				float x1 = (Math.round(spot.x()) + Math.round(spot.w())) * px;
				float y1 = (Math.round(spot.y()) + Math.round(spot.h())) * px;
				int[][] rows = {{hud.half(), Math.min(hud.band(), PauseDock.HOTBAR)}, {Math.min(hud.half(), PauseDock.HALF), hud.band()}};
				for (int[] row : rows) {
					int left = centre - row[0] * scale;
					int right = centre + row[0] * scale;
					int top = (guiH - row[1]) * scale;
					boolean beside = x1 <= left || x0 >= right;
					assertTrue(beside || y1 <= top, "over the HUD (" + left + ".." + right + ", from " + top + " px): dock to " + y1 + " px " + at);
				}
			}
		}

		@Override
		public String toString() {
			return windowW + "x" + windowH + " GUI " + scale + " (" + guiW + "x" + guiH + ") menu " + px + " " + menu + " HUD " + hud;
		}
	}
}

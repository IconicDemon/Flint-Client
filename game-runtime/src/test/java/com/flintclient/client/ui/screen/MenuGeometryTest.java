package com.flintclient.client.ui.screen;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.control.model.IntSetting;
import com.flintclient.client.ui.screen.MenuGeometry.Box;
import com.flintclient.client.ui.screen.MenuGeometry.Input;
import com.flintclient.client.ui.screen.MenuGeometry.Part;
import com.flintclient.client.ui.screen.MenuGeometry.Result;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class MenuGeometryTest {
	/**
	 * Windows in pixels: the owner's checklist (854×480 to 3840×2160, half-screen 960×1080, an odd 1366×768), short and wide,
	 * 640×480, Minecraft's least window, and a sweep of everything between.
	 */
	private static final int[][] NAMED = {
		{854, 480}, {1280, 720}, {1920, 1080}, {2560, 1440}, {3840, 2160}, {960, 1080}, {1366, 768}, {1920, 600}, {640, 480},
		{320, 240}, {1600, 900}, {1440, 900}, {2880, 1800}, {1280, 1024}, {800, 600}, {1024, 768}, {3440, 1440}, {2560, 1080},
	};

	private static int[][] windows() {
		List<int[]> out = new ArrayList<>(List.of(NAMED));
		for (int w = 320; w <= 3840; w += 173) {
			for (int h = 240; h <= 2160; h += 97) {
				out.add(new int[] {w, h});
			}
		}
		return out.toArray(int[][]::new);
	}

	/** The title for a window of {@code wPx × hPx} pixels, with text about as wide as the real menu's. */
	private static Input input(int wPx, int hPx, int squares, int slots) {
		Input in = new Input();
		in.unit = MenuGeometry.unitFor(wPx, hPx);
		in.width = Math.max(1, (int) (wPx / in.unit));
		in.height = Math.max(1, (int) (hPx / in.unit));
		in.footer = s -> Math.round(140 * s);
		in.footerFirst = s -> Math.round(52 * s);
		in.footerSecond = s -> Math.round(140 * s);
		in.footerOne = s -> Math.round(150 * s);
		in.copyrightW = s -> Math.round(170 * s);
		in.footerH = 20.0F;
		in.pill = s -> Math.round(84 * s);
		in.pillCompact = s -> Math.round(34 * s);
		in.toggle = s -> Math.round(78 * s);
		// Utilities, the only item before the account (no daily reward on the title, owner 12-20).
		in.icons = 1;
		in.iconWidth = i -> s -> Math.round(52 * s);
		in.iconCompact = i -> s -> Math.round(52 * s);
		in.squares = squares;
		in.slots = slots;
		return in;
	}

	private static Input input(int wPx, int hPx) {
		return input(wPx, hPx, 4, 0);
	}

	// ---------- the title's own size and the reference proportions (owner 12-21, 11:05 PM) ----------

	/** Minecraft's automatic GUI scale for a window: the largest with at least 320 × 240 GUI units. */
	private static int autoScale(int w, int h) {
		int g = 1;
		while (w / (g + 1) >= 320 && h / (g + 1) >= 240) {
			g++;
		}
		return g;
	}

	/** The title as the game lays it out: the window's own size on. */
	private static Input real(int wPx, int hPx) {
		Input in = input(wPx, hPx);
		in.adaptive = true;
		in.pxWidth = wPx;
		in.pxHeight = hPx;
		return in;
	}

	private static final int[][] DEVICES = {{1366, 768}, {1440, 900}, {1600, 900}, {1920, 1080}, {1920, 1200}, {2560, 1440},
		{2560, 1600}, {3440, 1440}, {3840, 2160}, {5120, 2880}, {1024, 768}, {1280, 1024}, {1280, 720}, {1413, 796}};

	@Test
	void theTitleTakesTheSameShareOfEveryScreen() {
		for (int[] wh : DEVICES) {
			Result r = MenuGeometry.compute(real(wh[0], wh[1]));
			Input in = real(wh[0], wh[1]);
			String at = wh[0] + "x" + wh[1];
			float px = MenuGeometry.adaptive(wh[0], wh[1]);
			// The buttons: 224 design units wide, 20 tall, at the window's own size (a pixel of rounding either way).
			assertEquals(MenuGeometry.BUTTON_W * px, r.column[0].w() * in.unit, in.unit + 1.0F, at + ": the buttons' width");
			assertEquals(MenuGeometry.BUTTON_H * px, r.column[0].h() * in.unit, in.unit + 1.0F, at + ": the buttons' height");
			// Height-limited or width-limited: on 16:9 the reference's share, about 23 % of the width; never more than a third.
			float share = r.column[0].w() / (float) in.width;
			assertTrue(share >= 0.15F && share <= 0.34F, at + ": the buttons take " + share + " of the width");
			// The logo near the top, clear space, the stack from a third down; the whole of it on screen, under the top bar.
			assertTrue(r.logo.shown(), at);
			assertTrue(r.logo.y() >= r.topBarBottom || r.logo.x() >= r.toggle.right(), at + ": the logo clear of the switch");
			assertTrue(r.logo.y() < in.height * 0.12F, at + ": the logo near the top");
			assertTrue(r.column[0].y() > in.height * 0.3F && r.column[0].y() < in.height * 0.42F, at + ": Singleplayer about a third down");
			assertTrue(r.logo.bottom() < r.column[0].y(), at + ": room between the logo and the stack");
			assertTrue(r.quit.bottom() <= in.height, at + ": on screen");
			if (r.corners) {
				assertTrue(r.quit.bottom() <= r.footer.y() || r.options.x() >= r.footer.right(), at + ": clear of the corner lines");
			}
			// Even gutters: between rows, halves and squares.
			int gutter = r.column[1].y() - r.column[0].bottom();
			assertEquals(gutter, r.column[3].x() - r.column[2].right(), 1, at + ": the halves' gutter");
			assertEquals(gutter, r.squares[1].x() - r.squares[0].right(), 1, at + ": the squares' gutter");
		}
	}

	@Test
	void onSixteenByNineTheStackIsTheReferencesShare() {
		for (int[] wh : new int[][] {{1920, 1080}, {2560, 1440}, {3840, 2160}, {1366, 768}}) {
			Input in = real(wh[0], wh[1]);
			Result r = MenuGeometry.compute(in);
			float stack = (r.quit.bottom() - r.logo.y()) / (float) in.height;
			assertEquals(0.54F, stack, 0.03F, wh[0] + "x" + wh[1] + ": logo top to Quit's foot");
			assertEquals(0.233F, r.column[0].w() / (float) in.width, 0.015F, wh[0] + "x" + wh[1] + ": the buttons' width");
		}
	}

	@Test
	void theLogoIsCrispOrFilteredNeverUneven() {
		for (int[] wh : DEVICES) {
			Result r = MenuGeometry.compute(real(wh[0], wh[1]));
			float p = r.logoPx;
			float whole = Math.round(p);
			assertTrue(p == whole || Math.abs(p - whole) > MenuGeometry.LOGO_SNAP, wh[0] + "x" + wh[1] + ": " + p);
		}
		assertEquals(3.0F, MenuGeometry.logoPx(1.0F / 0.94F, 2.5F), "close to 3 px per texel: snapped");
	}

	@Test
	void menuSizesScaleAboutTheirAnchorsOnTopOfTheWindowsSize() {
		Input in = real(1920, 1080);
		Result base = MenuGeometry.compute(in);
		in.size(Part.BUTTONS, 1.2F);
		Result big = MenuGeometry.compute(in);
		assertTrue(big.column[0].w() > base.column[0].w());
		assertEquals(base.column[0].x() + base.column[0].w() / 2.0F, big.column[0].x() + big.column[0].w() / 2.0F, 1.0F, "about its centre");
		assertEquals(base.logo.y(), big.logo.y(), "the logo stays put");
		in.size(Part.BUTTONS, 1.0F).size(Part.LOGO, 1.3F);
		Result logo = MenuGeometry.compute(in);
		assertEquals(base.logo.y(), logo.logo.y(), "the logo grows from its top");
		assertTrue(logo.logo.w() > base.logo.w());
	}

	@Test
	void aWindowTooShortForTheProportionsStillReflows() {
		for (int[] wh : new int[][] {{320, 240}, {854, 480}, {640, 480}, {1920, 600}}) {
			Input in = real(wh[0], wh[1]);
			Result r = MenuGeometry.compute(in);
			for (Box b : r.stackBoxes()) {
				assertTrue(b.y() >= 0 && b.bottom() <= in.height && b.x() >= 0 && b.right() <= in.width, wh[0] + "x" + wh[1] + " on screen: " + b);
			}
		}
	}

	// ---------- where Minecraft's own title draws its parts (the switch's glide targets) ----------

	// ---------- the unit: the window's height over 540, in half pixels ----------

	@Test
	void theUnitFollowsTheWindowsHeightInHalfPixels() {
		assertEquals(2.0F, MenuGeometry.unitFor(1920, 1080));
		assertEquals(1.5F, MenuGeometry.unitFor(1280, 720));
		assertEquals(2.5F, MenuGeometry.unitFor(2560, 1440));
		assertEquals(4.0F, MenuGeometry.unitFor(3840, 2160));
		assertEquals(1.5F, MenuGeometry.unitFor(1366, 768));
		assertEquals(2.0F, MenuGeometry.unitFor(960, 1080), "half-screen: still the height's");
		assertEquals(1.5F, MenuGeometry.unitFor(854, 480), "small windows stay legible (1.5 where the layout fits)");
		assertEquals(1.5F, MenuGeometry.unitFor(640, 480));
		assertEquals(1.0F, MenuGeometry.unitFor(320, 240), "never under one pixel");
		assertEquals(1.5F, MenuGeometry.unitFor(1920, 600));
		assertEquals(1.0F, MenuGeometry.unitFor(400, 1080), "a very narrow window: smaller, to keep 300 units across");
		// The Interface size applies to the title as to every Flint screen.
		assertEquals(2.5F, MenuGeometry.unitFor(1, 1920, 1080), "Larger");
		assertEquals(1.5F, MenuGeometry.unitFor(-1, 1920, 1080), "Smaller");
		assertEquals(com.flintclient.client.ui.kit.UiScale.flint(0, 2560, 1440, 300, 240), MenuGeometry.unitFor(2560, 1440), "the kit's rule");
	}

	// ---------- 1080p: the reference proportions ----------

	@Test
	void at1080pTheButtonsAreSlimAndTheGroupIsCentred() {
		Input in = input(1920, 1080);
		Result r = MenuGeometry.compute(in);
		// r6: 40 px buttons, 464 px wide, one 12 px gutter between rows, halves and squares; Singleplayer and Multiplayer full width.
		for (int i = 0; i < 2; i++) {
			assertEquals(MenuGeometry.BUTTON_W, r.column[i].w());
			assertEquals(MenuGeometry.BUTTON_H, r.column[i].h());
			assertEquals(r.column[0].y() + i * MenuGeometry.ROW, r.column[i].y());
			assertEquals((960 - MenuGeometry.BUTTON_W) / 2, r.column[i].x());
		}
		// Owner 12-21 (no badge, no event button): the logo and the stack one group, centred in the window (owner 9 PM: "not in
		// the middle" at 36 %), the air under the logo r6's air under the badge (16 % of the height), so no gap is left where either was.
		int groupTop = r.logo.y();
		int groupBottom = r.quit.bottom();
		assertEquals(Math.round(540 * MenuGeometry.GROUP_MIDDLE), (groupTop + groupBottom) / 2.0F, 1.0F, "the group's middle");
		assertEquals(groupTop, 540 - groupBottom, 1, "as much room above the group as below it");
		assertEquals(Math.round(540 * MenuGeometry.LOGO_AIR), r.column[0].y() - r.logo.bottom(), "the air under the logo");
		assertEquals(MenuGeometry.LOGO_H, r.logo.h(), "the logo alone: no badge under it");
		assertTrue(r.column[0].y() > Math.round(540 * 0.45F) && r.column[0].y() < Math.round(540 * 0.55F), "the stack about halfway down");
		assertEquals(MenuGeometry.ROW, r.pitch);
		assertEquals(r.column[2].y(), r.column[3].y(), "Partnered Servers | Screenshots side by side");
		assertEquals(MenuGeometry.HALF_W, r.column[2].w());
		assertEquals(r.column[2].x(), r.column[0].x());
		assertEquals(r.column[0].right(), r.column[3].right());
		assertEquals(r.column[3].y() + MenuGeometry.ROW, r.squares[0].y());
		assertEquals(r.squares[0].y() + MenuGeometry.ROW, r.options.y());
		assertEquals(r.options.y(), r.quit.y(), "Options | Quit side by side");
		assertEquals(r.squares[0].y() + MenuGeometry.ROW, r.stackBoxes().stream().mapToInt(Box::y).max().getAsInt(), "Options | Quit the last row");
		assertFalse(r.folded);
		assertFalse(r.stacked);
		assertFalse(r.compactBar);
		// The logo: whole pixels per texel (2 at 1080p: 512 px), centred, rising beside the account and switch.
		assertEquals(2, r.logoPixels);
		assertEquals(256, r.logo.w());
		assertEquals((960 - 256) / 2, r.logo.x());
		assertTrue(r.logo.bottom() < r.column[0].y());
		// The switch top-left on the corner margins (owner 12-21: where it was before r6), the account top-right, one row.
		assertEquals(MenuGeometry.barSide(960), r.toggle.x());
		assertEquals(MenuGeometry.barTop(540), r.toggle.y());
		assertEquals(r.toggle.y(), r.pill.y(), "the switch and the account on one row");
		assertEquals(960 - MenuGeometry.barSide(960), r.pill.right());
		assertFalse(r.wrappedBar);
		assertEquals(2, r.footerLines);
		assertTrue(r.corners);
		assertTrue(r.copyrightShown);
		assertSound(r, in, "1920×1080");
	}

	@Test
	void theSwitchIsInTheSameCornerOnBothMenus() {
		int[][] sizes = {{854, 480}, {1280, 720}, {1920, 1080}, {2560, 1440}};
		for (int[] s : sizes) {
			Input in = input(s[0], s[1]);
			Result r = MenuGeometry.compute(in);
			Box vanilla = MenuGeometry.switchBox(in.toggle, in.width, in.height, r.scale(Part.SWITCH));
			String at = s[0] + "×" + s[1];
			assertEquals(r.toggle.x(), vanilla.x(), at);
			assertEquals(r.toggle.y(), vanilla.y(), at);
			assertEquals(r.toggle.w(), vanilla.w(), at);
			assertEquals(r.toggle.h(), vanilla.h(), at);
			assertEquals(MenuGeometry.barSide(in.width), vanilla.x(), at + ": its left edge on the corner margin");
			assertEquals(MenuGeometry.barTop(in.height), vanilla.y(), at + ": its top on the corner margin");
		}
	}

	@Test
	void theLogoStaysCrispAndAboutAThirdWiderThanTheButtons() {
		int[][] sizes = {{1280, 720, 2}, {1920, 1080, 2}, {2560, 1440, 3}, {3840, 2160, 5}, {854, 480, 2}};
		for (int[] s : sizes) {
			Result r = MenuGeometry.compute(input(s[0], s[1]));
			assertEquals(s[2], r.logoPixels, s[0] + "×" + s[1]);
		}
	}

	// ---------- re-flow ----------

	@Test
	void everyWindowKeepsEveryControlOnScreenAndApart() {
		for (int[] w : windows()) {
			for (int squares : new int[] {3, 4, 9}) {
				Input in = input(w[0], w[1], squares, 3);
				assertSound(MenuGeometry.compute(in), in, w[0] + "×" + w[1] + " with " + squares + " squares");
			}
		}
	}

	@Test
	void everyPartAtTwiceItsSizeStaysSound() {
		for (int[] w : NAMED) {
			Input in = input(w[0], w[1]);
			for (Part part : Part.values()) {
				in.size(part, 2.0F);
			}
			assertSound(MenuGeometry.compute(in), in, w[0] + "×" + w[1] + " at 200 %");
		}
	}

	@Test
	void aShortWindowFoldsTheSquaresBesideOptionsAndQuit() {
		Input in = input(800, 150);
		Result r = MenuGeometry.compute(in);
		assertTrue(r.folded, "folded");
		assertEquals(MenuGeometry.PITCHES[MenuGeometry.PITCHES.length - 1], r.pitch, "the rows tightened first");
		for (Box square : r.squares) {
			assertEquals(r.options.y(), square.y(), "beside Options | Quit");
		}
		assertTrue(r.squares[1].right() < r.options.x());
		assertTrue(r.squares[2].x() > r.quit.right());
		assertSound(r, in, "800×150");
	}

	@Test
	void aNarrowWindowStacksItsHalvesAndWrapsItsSquares() {
		Input in = input(200, 600, 9, 0);
		Result r = MenuGeometry.compute(in);
		assertTrue(r.stacked, "halves under 90 units stack");
		assertEquals(r.column[2].w(), r.column[0].w());
		assertTrue(r.column[3].y() > r.column[2].y());
		assertTrue(r.quit.y() > r.options.y());
		assertTrue(r.squares[r.squares.length - 1].y() > r.squares[0].y(), "the squares wrap onto another row");
		assertEquals(0, r.logoPixels, "narrower than the logo at one pixel per texel: the stack alone");
		assertFalse(r.logo.shown(), "no logo, and nothing in its place");
		assertSound(r, in, "200×600");
	}

	@Test
	void aNarrowerWindowPutsTheAccountOnARowUnderTheSwitch() {
		Input in = input(160, 600);
		Result r = MenuGeometry.compute(in);
		assertTrue(r.compactBar);
		assertTrue(r.wrappedBar);
		assertTrue(r.pill.y() >= r.toggle.bottom(), "the account on a row under the switch");
		assertEquals(r.pill.y(), r.icons[0].y());
		assertTrue(r.column[0].y() >= r.pill.bottom(), "the stack under both rows");
		assertSound(r, in, "160×600");
	}

	@Test
	void minecraftsLeastWindowStillHoldsTheWholeMenu() {
		Input in = input(320, 240);
		Result r = MenuGeometry.compute(in);
		assertSound(r, in, "320×240");
	}

	@Test
	void theSmallWindowsTheOwnerChecksKeepTheLogoAndTheWholeStack() {
		for (int[] s : new int[][] {{854, 480}, {1280, 720}, {1366, 768}, {1920, 1080}, {2560, 1440}}) {
			Result r = MenuGeometry.compute(input(s[0], s[1]));
			String at = s[0] + "×" + s[1];
			assertTrue(r.logo.shown() && r.logoPixels > 0, at + ": the logo");
			assertFalse(r.folded, at + ": not folded");
			assertFalse(r.compactBar, at + ": the full account pill");
			assertTrue(r.corners && r.copyrightShown, at + ": the corner lines");
			assertTrue(r.column[0].y() - r.logo.bottom() >= MenuGeometry.LOGO_GAPS[0], at + ": air under the logo");
		}
	}

	@Test
	void partsAskedLargerGiveWayOnASmallWindowBeforeTheLogoHides() {
		Input in = input(320, 240);
		for (Part part : Part.values()) {
			in.size(part, 2.0F);
		}
		Result r = MenuGeometry.compute(in);
		float sb = r.scale(Part.BUTTONS);
		assertTrue(sb >= 1.0F && sb < 2.0F, "the buttons gave way: " + sb);
		// The 44 px top bar (r5) leaves no room for Minecraft's logo here at 200 %; the title no longer draws it (the Flint lockup).
		assertSound(r, in, "320×240 at 200 %");
	}

	@Test
	void theHalfScreenWindowKeepsItsHalves() {
		Input in = input(960, 1080);
		Result r = MenuGeometry.compute(in);
		assertFalse(r.stacked);
		assertFalse(r.compactBar);
		assertEquals(2, r.logoPixels);
		assertSound(r, in, "960×1080");
	}

	/**
	 * Everything on screen, nothing overlapping: the stack, the logo, the top bar, the corner lines (as shown), Quick Play;
	 * halves at least {@link MenuGeometry#HALF_MIN} wide or stacked.
	 */
	private static void assertSound(Result r, Input in, String at) {
		List<Box> stack = r.stackBoxes();
		List<Box> all = new ArrayList<>(stack);
		all.add(r.logo);
		all.add(r.toggle);
		all.add(r.pill);
		java.util.Collections.addAll(all, r.icons);
		for (Box b : all) {
			assertTrue(b.x() >= 0 && b.y() >= 0 && b.right() <= in.width && b.bottom() <= in.height, at + ": on screen " + b);
		}
		for (Box b : stack) {
			assertTrue(b.y() >= r.logo.bottom(), at + ": below the logo " + b);
			assertTrue(b.w() >= MenuGeometry.HALF_MIN || b.w() == b.h() || b.w() == r.column[0].w(), at + ": halves wide enough " + b);
		}
		List<Box> top = new ArrayList<>(List.of(r.toggle, r.pill));
		java.util.Collections.addAll(top, r.icons);
		for (Box b : top) {
			assertFalse(r.logo.overlaps(b), at + ": logo and the top bar " + b);
			for (Box s : stack) {
				assertFalse(s.overlaps(b), at + ": " + s + " and the top bar " + b);
			}
		}
		for (int i = 0; i < stack.size(); i++) {
			for (int j = i + 1; j < stack.size(); j++) {
				assertFalse(stack.get(i).overlaps(stack.get(j)), at + ": " + stack.get(i) + " and " + stack.get(j));
			}
		}
		List<Box> bar = new ArrayList<>(List.of(r.toggle, r.pill));
		java.util.Collections.addAll(bar, r.icons);
		for (int i = 0; i < bar.size(); i++) {
			for (int j = i + 1; j < bar.size(); j++) {
				assertFalse(bar.get(i).overlaps(bar.get(j)), at + ": top bar " + bar.get(i) + " and " + bar.get(j));
			}
		}
		if (r.corners) {
			assertTrue(r.footer.bottom() <= in.height && r.footer.x() >= 0, at + ": footer on screen");
			for (Box b : stack) {
				assertFalse(b.overlaps(r.footer), at + ": footer and " + b);
			}
			assertFalse(r.logo.overlaps(r.footer), at + ": footer and the logo");
		}
		if (r.copyrightShown) {
			float sv = r.scale(Part.VERSION);
			int copyW = in.copyrightW.at(sv);
			int side = MenuGeometry.barSide(in.width);
			int line = (int) Math.ceil(in.footerH / 2.0F * sv);
			int lineTop = r.copyrightOnFirst ? r.footerY - 2 * line : r.footerY - line;
			Box copyright = new Box(in.width - side - copyW, lineTop, copyW, line, sv, true);
			assertTrue(copyright.x() >= 0, at + ": copyright on screen");
			for (Box b : stack) {
				assertFalse(b.overlaps(copyright), at + ": copyright and " + b);
			}
			int leftW = r.footerLines == 2 ? (r.copyrightOnFirst ? in.footerFirst.at(sv) : in.footerSecond.at(sv)) : in.footerOne.at(sv);
			assertTrue(side + leftW < copyright.x(), at + ": copyright clear of the version line");
		}
		if (r.railVisible) {
			Box rail = new Box(r.railX, r.railY, r.railW, r.railH, 1.0F, true);
			for (Box b : stack) {
				assertFalse(rail.overlaps(b), at + ": Quick Play and " + b);
			}
		}
	}

	// ---------- the fit audit (12-22) ----------

	@Test
	void theTitleIsNotStaleRightAfterItLaysItselfOut() {
		// Snap's half screen, 1280x1440, portrait, and the usual ones, each on the title's own unit.
		for (int[] wh : new int[][] {{960, 1080}, {1280, 1440}, {1080, 1920}, {1920, 2160}, {1920, 1080}, {854, 480}, {5120, 1440}}) {
			float unit = MenuGeometry.unitFor(wh[0], wh[1]);
			int w = MenuGeometry.units(wh[0], unit);
			int h = MenuGeometry.units(wh[1], unit);
			assertFalse(MenuGeometry.stale(w, h, wh[0], wh[1], unit), wh[0] + "x" + wh[1] + ": stale right after it was laid out");
		}
		// The pages' unit (at least 520 units wide) differs on the narrow ones: tested against it, the title was stale every frame.
		for (int[] wh : new int[][] {{960, 1080}, {1280, 1440}, {1080, 1920}}) {
			float title = MenuGeometry.unitFor(wh[0], wh[1]);
			float pages = com.flintclient.client.ui.kit.UiScale.flint(0, wh[0], wh[1], 520, 240, 1.0F);
			assertTrue(pages != title, wh[0] + "x" + wh[1] + ": the pages' unit is the title's here");
			assertTrue(MenuGeometry.stale(MenuGeometry.units(wh[0], title), MenuGeometry.units(wh[1], title), wh[0], wh[1], pages));
		}
		// A real resize still lays it out again.
		float unit = MenuGeometry.unitFor(960, 1080);
		assertTrue(MenuGeometry.stale(MenuGeometry.units(960, unit), MenuGeometry.units(1080, unit), 1000, 1080, MenuGeometry.unitFor(1000, 1080)));
	}

	@Test
	void aTallWindowKeepsTheStackUnderTheLogoAsOnSixteenByNine() {
		for (int[] wh : new int[][] {{1080, 1920}, {1440, 2560}, {900, 1600}, {768, 1366}}) {
			Input in = real(wh[0], wh[1]);
			Result r = MenuGeometry.compute(in);
			String at = wh[0] + "x" + wh[1];
			float sb = r.scale(Part.BUTTONS);
			assertTrue(r.logo.shown() && r.logo.y() < in.height * 0.1F, at + ": the logo near the top");
			int gap = r.column[0].y() - r.logo.bottom();
			assertTrue(gap <= Math.round(MenuGeometry.LOGO_TO_FIRST * sb) + 1, at + ": the stack right under the logo (" + gap + ")");
			assertTrue(gap >= MenuGeometry.LOGO_GAPS[0] * sb, at + ": clear space under the logo (" + gap + ")");
			for (Box b : r.stackBoxes()) {
				assertTrue(b.x() >= 0 && b.right() <= in.width && b.y() >= r.logo.bottom() && b.bottom() <= in.height, at + ": on screen, under the logo " + b);
			}
		}
		// Square and wider keep their composition: Singleplayer a quarter down plus 58 design units.
		for (int[] wh : new int[][] {{1920, 1080}, {2560, 1440}, {1280, 1024}, {1024, 768}, {1080, 1080}, {5120, 1440}}) {
			Input in = real(wh[0], wh[1]);
			Result r = MenuGeometry.compute(in);
			float first = in.height / 4.0F + MenuGeometry.FIRST_BELOW_QUARTER * r.scale(Part.BUTTONS);
			assertEquals(first, r.column[0].y(), 1.0F, wh[0] + "x" + wh[1] + ": Singleplayer's place");
		}
		// Between square and 4:5 it eases in: no jump through square.
		float last = MenuGeometry.compute(real(1080, 1080)).column[0].y() * real(1080, 1080).unit;
		for (int h = 1090; h <= 1400; h += 10) {
			float y = MenuGeometry.compute(real(1080, h)).column[0].y() * real(1080, h).unit;
			assertTrue(Math.abs(y - last) <= 16, "1080x" + h + ": Singleplayer moved " + (y - last) + " px in a 10 px step");
			last = y;
		}
	}

	@Test
	void theCornerLinesClearTheRowsNotTheLogo() {
		// The logo is at the top and the corner lines at the foot: a logo wider than the rows doesn't push the version lines onto
		// one line (the audit's 1280x720) or away.
		for (int[] wh : DEVICES) {
			Input in = real(wh[0], wh[1]);
			Result r = MenuGeometry.compute(in);
			String at = wh[0] + "x" + wh[1];
			assertTrue(r.corners, at + ": the corner lines show");
			assertEquals(2, r.footerLines, at + ": both version lines");
		}
		// A short window, its rows level with the corner lines: these clear the rows (narrower than the logo) sideways, so both
		// version lines stay (measured against the logo's width they went to one line).
		Input in = real(640, 280);
		Result r = MenuGeometry.compute(in);
		assertTrue(r.logo.w() > r.column[0].w(), "640x280: the logo wider than the rows");
		assertEquals(2, r.footerLines, "640x280: both version lines");
		assertSound(r, in, "640x280");
	}

	// ---------- sizing helpers ----------

	@Test
	void fittingCapsTheLargestPartsFirst() {
		// Room for a sum of 3.5: the 2.0 and the 1.8 give way to 1.25 together; the 0.5 keeps its size.
		float[] fitted = MenuGeometry.fit(new float[] {2.0F, 1.8F, 0.5F}, 0.5F, s -> s[0] + s[1] + s[2] <= 3.0F);
		assertArrayEquals(new float[] {1.25F, 1.25F, 0.5F}, fitted, 0.0001F);
		assertArrayEquals(new float[] {1.0F, 2.0F}, MenuGeometry.fit(new float[] {1.0F, 2.0F}, 0.5F, s -> true), "fits as asked");
		assertArrayEquals(new float[] {1.0F, 1.0F}, MenuGeometry.fit(new float[] {1.0F, 2.0F}, 0.5F, s -> false), "never under 100 %");
	}

	@Test
	void theSizesAreGameOptionsInThePartsOrder() {
		assertEquals(Part.values().length, GameOptions.MENU_SIZES.size());
		for (IntSetting size : GameOptions.MENU_SIZES) {
			assertTrue(GameOptions.ALL.contains(size), size.id() + " is saved with the game options");
			assertEquals(100, size.defaultValue());
			assertEquals(50, size.min());
			assertEquals(200, size.max());
			assertEquals(10, size.step());
			assertEquals("100%", size.format(100));
		}
		assertNotNull(GameOptions.MENU_SIZE_LOGO);
		assertEquals("menuSizeLogo", GameOptions.MENU_SIZES.get(Part.LOGO.ordinal()).id());
		assertEquals("menuSizeTopRight", GameOptions.MENU_SIZES.get(Part.TOP_RIGHT.ordinal()).id());
	}
}

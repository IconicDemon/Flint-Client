package com.flintclient.client.ui.screen;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.control.model.IntSetting;
import com.flintclient.client.ui.screen.MenuGeometryOld.Box;
import com.flintclient.client.ui.screen.MenuGeometryOld.Input;
import com.flintclient.client.ui.screen.MenuGeometryOld.Part;
import com.flintclient.client.ui.screen.MenuGeometryOld.Result;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class MenuGeometryOldTest {
	/** Windows from the menu's least size (520 × 240 units) to a large one. */
	private static final int[][] WINDOWS = windows();
	private static final float[] UNITS = {1.0F, 1.6F, 2.0F, 2.7F, 3.7F};

	private static int[][] windows() {
		List<int[]> out = new ArrayList<>();
		for (int w = 520; w <= 1500; w += 61) {
			for (int h = 240; h <= 560; h += 23) {
				out.add(new int[] {w, h});
			}
		}
		out.add(new int[] {520, 240});
		out.add(new int[] {662, 372});
		out.add(new int[] {691, 370});
		return out.toArray(int[][]::new);
	}

	private static Input input(int w, int h, float unit, int footerWidth, int slots) {
		Input in = new Input();
		in.width = w;
		in.height = h;
		in.unit = unit;
		in.logo = s -> Math.round(58 * s);
		in.footer = s -> Math.round(footerWidth * s);
		in.pill = s -> Math.round(62 * s);
		in.toggle = s -> Math.round(71 * s);
		in.footerCap = 2.54F;
		in.footerDescent = 1.08F;
		in.slots = slots;
		in.copyright = (int) Math.ceil(11.0F * 3 / unit) + 3;
		return in;
	}

	// ---------- 100 %: exactly the layout from before menu sizes ----------

	/** The main menu's layout as it was before part sizes (1.0.2's MenuLayout.apply), for comparison. */
	private record Old(int topBarBottom, int logoY, int[][] column, int[] quit, int footerY, int[][] icons, int[] pill, int[] toggle,
		boolean rail, int[] railBox, int[] news, boolean newsShown, int[] rewards, boolean rewardsShown) {
	}

	private static Old old(Input in, int pillW, int toggleW) {
		int width = in.width;
		int height = in.height;
		int marginTop = Math.clamp(Math.round(height * 0.028F), 6, 11);
		int marginSide = Math.clamp(Math.round(width * 0.018F), 6, 12);
		int marginBottom = Math.clamp(Math.round(height * 0.066F), 8, 18);
		int topBarBottom = marginTop + 13;
		int logoGap = 14;
		int buttonGap = 4;
		int storeGap = 6;
		int quitGap = 20;
		int footerGap = 9;
		int available = height - topBarBottom - 6 - marginBottom;
		int total = 15 + logoGap + (5 * 15 + 3 * buttonGap + storeGap) + quitGap + 13 + footerGap;
		if (total > available) {
			logoGap = 8;
			quitGap = 10;
			storeGap = 4;
			buttonGap = 3;
			footerGap = 7;
			total = 15 + logoGap + (5 * 15 + 3 * buttonGap + storeGap) + quitGap + 13 + footerGap;
		}
		int top = Math.round(height * 0.54F - total / 2.0F);
		top = Math.max(top, topBarBottom + 6);
		top = Math.min(top, Math.max(topBarBottom + 6, height - marginBottom - total));
		int columnX = (width - 96) / 2;
		int y = top + 15 + logoGap;
		int[][] column = new int[5][];
		for (int i = 0; i < 5; i++) {
			if (i == 4) {
				y += storeGap - buttonGap;
			}
			column[i] = new int[] {columnX, y, 96, 15};
			y += 15 + buttonGap;
		}
		y += quitGap - buttonGap;
		int[] quit = {(width - 66) / 2, y, 66, 13};
		int footerY = y + 13 + footerGap;
		int x = width - marginSide;
		int[][] icons = new int[4][];
		for (int i = 3; i >= 0; i--) {
			x -= 13;
			icons[i] = new int[] {x, marginTop, 13, 13};
			x -= 3;
		}
		int[] pill = {x - pillW, marginTop, pillW, 13};
		int[] toggle = {marginSide, marginTop, toggleW, 13};
		int railW = 13 + 6;
		int railH = in.slots * 13 + (in.slots - 1) * 4 + 6;
		int railX = Math.clamp(Math.round(width * 0.013F), 4, 8);
		int railY = Math.round(height / 2.0F - railH / 2.0F);
		boolean rail = in.slots > 0 && railX + railW + 8 <= columnX && railY >= topBarBottom + 4 && railY + railH <= height - 4;
		int clearRight = columnX + 96 + 8;
		int cardSide = Math.clamp(Math.round(width * 0.036F), 8, 20);
		int cardBottom = Math.max(Math.clamp(Math.round(height * 0.066F), 8, 18), in.copyright);
		int cardW = Math.min(88, width - cardSide - clearRight);
		// The What's new card is NEWS_H tall since owner round 5 (its summary on two lines).
		int cardY = height - cardBottom - MenuGeometryOld.NEWS_H;
		int[] news = {width - cardSide - Math.max(cardW, 1), cardY, Math.max(cardW, 1), MenuGeometryOld.NEWS_H};
		boolean newsShown = cardW >= 64 && cardY >= topBarBottom + 8;
		cardY -= 33 + 5;
		int[] rewards = {width - cardSide - Math.max(cardW, 1), cardY, Math.max(cardW, 1), 33};
		boolean rewardsShown = cardW >= 64 && cardY >= topBarBottom + 8;
		return new Old(topBarBottom, top, column, quit, footerY, icons, pill, toggle, rail, new int[] {railX, railY, railW, railH}, news,
			newsShown, rewards, rewardsShown);
	}

	private static int[] rect(Box box) {
		return new int[] {box.x(), box.y(), box.w(), box.h()};
	}

	@Test
	void atOneHundredPercentEverythingIsWhereItAlwaysWas() {
		for (int footerWidth : new int[] {70, 100, 130}) {
			for (int slots = 0; slots <= 5; slots += 5) {
				for (float unit : UNITS) {
					for (int[] window : WINDOWS) {
						Input in = input(window[0], window[1], unit, footerWidth, slots);
						Result r = MenuGeometryOld.compute(in);
						Old o = old(in, 62, 71);
						String at = window[0] + "×" + window[1] + " @" + unit + " footer " + footerWidth;
						assertEquals(o.topBarBottom(), r.topBarBottom, at);
						assertEquals(o.logoY(), r.logo.y(), at);
						assertEquals(15, r.logo.h(), at);
						for (int i = 0; i < 5; i++) {
							assertArrayEquals(o.column()[i], rect(r.column[i]), at + " button " + i);
						}
						assertArrayEquals(o.quit(), rect(r.quit), at);
						assertEquals(o.footerY(), r.footerY, at);
						for (int i = 0; i < 4; i++) {
							assertArrayEquals(o.icons()[i], rect(r.icons[i]), at + " icon " + i);
						}
						assertArrayEquals(o.pill(), rect(r.pill), at);
						assertArrayEquals(o.toggle(), rect(r.toggle), at);
						assertEquals(o.rail(), r.railVisible, at);
						assertArrayEquals(o.railBox(), new int[] {r.railX, r.railY, r.railW, r.railH}, at);
						assertEquals(o.newsShown(), r.news.shown(), at);
						assertArrayEquals(o.news(), rect(r.news), at);
						assertEquals(o.rewardsShown(), r.rewards.shown(), at);
						if (o.rewardsShown()) {
							assertArrayEquals(o.rewards(), rect(r.rewards), at);
						}
						for (Part part : Part.values()) {
							assertEquals(1.0F, r.scale(part), at + " " + part);
						}
					}
				}
			}
		}
	}

	@Test
	void minecraftsTitleScreenPlacesItsCardsAsBeforeAtOneHundredPercent() {
		// Minecraft's own title screen keeps its cards right of its button column, wherever that ends.
		for (int[] window : WINDOWS) {
			for (int clearRight = window[0] / 2; clearRight < window[0]; clearRight += 17) {
				int width = window[0];
				int height = window[1];
				int topBarBottom = Math.clamp(Math.round(height * 0.028F), 6, 11) + 13;
				int copyright = 14;
				Box[] cards = MenuGeometryOld.cards(true, true, 1.0F, 1.0F, 2.7F, width, height, clearRight, topBarBottom, copyright);
				int cardSide = Math.clamp(Math.round(width * 0.036F), 8, 20);
				int cardBottom = Math.max(Math.clamp(Math.round(height * 0.066F), 8, 18), copyright);
				int cardW = Math.min(88, width - cardSide - clearRight);
				int cardY = height - cardBottom - MenuGeometryOld.NEWS_H;
				String at = width + "×" + height + " clear " + clearRight;
				boolean newsShown = cardW >= 64 && cardY >= topBarBottom + 8;
				assertEquals(newsShown, cards[0].shown(), at);
				assertArrayEquals(new int[] {width - cardSide - Math.max(cardW, 1), cardY, Math.max(cardW, 1), MenuGeometryOld.NEWS_H}, rect(cards[0]), at);
				cardY -= 38;
				boolean rewardsShown = cardW >= 64 && cardY >= topBarBottom + 8;
				assertEquals(rewardsShown, cards[1].shown(), at);
				if (rewardsShown) {
					assertArrayEquals(new int[] {width - cardSide - cardW, cardY, cardW, 33}, rect(cards[1]), at);
				}
			}
		}
	}

	// ---------- any sizes: nothing overlaps, nothing leaves the screen ----------

	private static List<Box> shown(Result r, Input in) {
		List<Box> boxes = new ArrayList<>();
		boxes.add(r.logo);
		for (Box b : r.column) {
			boxes.add(b);
		}
		boxes.add(r.quit);
		boxes.add(r.footer);
		boxes.add(r.toggle);
		boxes.add(r.pill);
		for (Box b : r.icons) {
			boxes.add(b);
		}
		if (r.news != null && r.news.shown()) {
			boxes.add(r.news);
		}
		if (r.rewards != null && r.rewards.shown()) {
			boxes.add(r.rewards);
		}
		if (r.railVisible) {
			boxes.add(new Box(r.railX, r.railY, r.railW, r.railH, 1.0F, true));
		}
		return boxes;
	}

	private static void assertSound(Result r, Input in, String at) {
		List<Box> boxes = shown(r, in);
		for (Box b : boxes) {
			assertTrue(b.x() >= 0 && b.y() >= 0 && b.right() <= in.width && b.bottom() <= in.height, at + ": off screen " + b);
			assertTrue(b.w() > 0 && b.h() > 0, at + ": empty " + b);
		}
		for (int i = 0; i < boxes.size(); i++) {
			for (int j = i + 1; j < boxes.size(); j++) {
				assertFalse(boxes.get(i).overlaps(boxes.get(j)), at + ": " + boxes.get(i) + " overlaps " + boxes.get(j));
			}
		}
		// Clear room round the parts that hold text: the top bar's two ends, the stack under the bar.
		assertTrue(r.toggle.right() + MenuGeometryOld.CLEAR <= r.pill.x(), at + ": the switch comes too near the account");
		assertTrue(r.logo.y() >= r.topBarBottom + 6, at + ": the logo under the top bar");
		float floor = MenuGeometryOld.least(in.unit);
		for (Part part : Part.values()) {
			float asked = Math.max(floor, in.asked[part.ordinal()]);
			float drawn = r.scale(part);
			assertTrue(drawn <= asked + 0.0001F, at + ": " + part + " drawn larger than asked");
			assertTrue(drawn >= Math.min(asked, 1.0F) - 0.0001F, at + ": " + part + " drawn " + drawn + ", under both 100 % and " + asked);
			assertTrue(drawn * in.unit >= 0.999F, at + ": " + part + " under a pixel per unit");
		}
		// The hit areas are the drawn sizes.
		float sb = r.scale(Part.BUTTONS);
		for (Box b : r.column) {
			assertEquals(MenuGeometryOld.scaled(MenuGeometryOld.BUTTON_W, sb), b.w(), at);
			assertEquals(MenuGeometryOld.scaled(MenuGeometryOld.BUTTON_H, sb), b.h(), at);
			assertEquals(sb, b.scale(), at);
		}
		float st = r.scale(Part.TOP_RIGHT);
		for (Box b : r.icons) {
			assertEquals(MenuGeometryOld.scaled(MenuGeometryOld.ICON_BUTTON, st), b.w(), at);
		}
		assertEquals(Math.round(62 * st), r.pill.w(), at);
		assertEquals(Math.round(71 * r.scale(Part.SWITCH)), r.toggle.w(), at);
		for (Box card : new Box[] {r.news, r.rewards}) {
			if (card != null && card.shown()) {
				assertEquals(MenuGeometryOld.scaled(card == r.news ? MenuGeometryOld.NEWS_H : MenuGeometryOld.CARD_H, card.scale()), card.h(), at);
				assertTrue(card.w() >= MenuGeometryOld.scaled(MenuGeometryOld.CARD_MIN_W, card.scale()) - 1, at + ": a card narrower than its least");
			}
		}
	}

	@Test
	void noSizesOverlapOrLeaveTheScreen() {
		float[] sizes = {0.5F, 0.6F, 0.8F, 1.0F, 1.3F, 1.5F, 1.8F, 2.0F};
		Random random = new Random(1_003);
		for (float unit : UNITS) {
			for (int[] window : WINDOWS) {
				for (int round = 0; round < 60; round++) {
					Input in = input(window[0], window[1], unit, 70 + random.nextInt(70), random.nextInt(6));
					for (Part part : Part.values()) {
						in.size(part, round == 0 ? 2.0F : round == 1 ? 0.5F : sizes[random.nextInt(sizes.length)]);
					}
					in.news = round % 7 != 3;
					assertSound(MenuGeometryOld.compute(in), in, window[0] + "×" + window[1] + " @" + unit + " round " + round);
				}
			}
		}
	}

	@Test
	void everyPartAtTwiceItsSizeFitsTheSmallestWindow() {
		Input in = input(520, 240, 2.0F, 110, 5);
		for (Part part : Part.values()) {
			in.size(part, 2.0F);
		}
		Result r = MenuGeometryOld.compute(in);
		assertSound(r, in, "520×240 at 200 %");
		assertEquals(2.0F, r.scale(Part.SWITCH), "the top bar has room for both ends at 200 %");
		assertEquals(2.0F, r.scale(Part.TOP_RIGHT));
		assertTrue(r.scale(Part.BUTTONS) < 2.0F, "the stack gives way in a short window");
		assertTrue(r.scale(Part.BUTTONS) > 1.0F, "but only as far as it must");
	}

	@Test
	void eachPartGrowsAboutItsOwnAnchor() {
		int w = 800;
		int h = 450;
		Input base = input(w, h, 2.7F, 100, 0);
		Result normal = MenuGeometryOld.compute(base);
		for (float s : new float[] {0.5F, 1.5F, 2.0F}) {
			Input in = input(w, h, 2.7F, 100, 0);
			for (Part part : Part.values()) {
				in.size(part, s);
			}
			Result r = MenuGeometryOld.compute(in);
			assertSound(r, in, "800×450 at " + s);
			// The logo and the buttons about the middle.
			assertEquals(w / 2.0F, r.logo.x() + r.logo.w() / 2.0F, 1.0F);
			assertEquals(w / 2.0F, r.column[0].x() + r.column[0].w() / 2.0F, 1.0F);
			assertEquals(w / 2.0F, r.footer.x() + r.footer.w() / 2.0F, 1.0F);
			// The switch from its top-left corner, the account and icons from the top-right one.
			assertEquals(normal.toggle.x(), r.toggle.x());
			assertEquals(normal.toggle.y(), r.toggle.y());
			assertEquals(normal.icons[3].right(), r.icons[3].right());
			assertEquals(normal.icons[3].y(), r.icons[3].y());
			// The cards from the bottom-right one.
			assertEquals(normal.news.right(), r.news.right());
			assertEquals(normal.news.bottom(), r.news.bottom());
			assertEquals(s, r.news.scale(), 0.0001F);
			assertEquals(MenuGeometryOld.scaled(MenuGeometryOld.CARD_W, s), r.news.w());
		}
	}

	@Test
	void aCardWithoutRoomIsDrawnSmallerThenHides() {
		// 200 % asked, room for a card a little over 1.5 times its least width: drawn at 1.5.
		int width = 600;
		int clearRight = width - 20 - 100;
		Box[] cards = MenuGeometryOld.cards(true, true, 2.0F, 2.0F, 2.7F, width, 400, clearRight, 24, 14);
		assertTrue(cards[0].shown());
		assertEquals(1.55F, cards[0].scale(), 0.0001F);
		assertTrue(cards[0].w() <= 100);
		assertTrue(cards[1].bottom() <= cards[0].y(), "Daily rewards stays above What's new");
		// Less room than the card's least width at 100 %: hidden, as it always was.
		Box[] none = MenuGeometryOld.cards(true, true, 2.0F, 2.0F, 2.7F, width, 400, width - 20 - 60, 24, 14);
		assertFalse(none[0].shown());
		assertFalse(none[1].shown());
		// A card asked smaller fits where 100 % wouldn't.
		Box[] small = MenuGeometryOld.cards(true, false, 0.5F, 1.0F, 2.7F, width, 400, width - 20 - 60, 24, 14);
		assertTrue(small[0].shown());
		assertEquals(0.5F, small[0].scale(), 0.0001F);
		assertEquals(44, small[0].w());
	}

	@Test
	void theNewPartsKeepClearOfEverythingInEveryWindow() {
		for (int[] window : WINDOWS) {
			for (float unit : UNITS) {
				for (int slots : new int[] {0, 3, 5}) {
					Input in = input(window[0], window[1], unit, 120, slots);
					in.buttons = 6;
					in.discord = true;
					in.showcase = true;
					in.externals = 3;
					Result r = MenuGeometryOld.compute(in);
					String at = window[0] + "x" + window[1] + " @" + unit + " slots " + slots;
					List<Box> placed = new ArrayList<>();
					for (Box b : r.column) {
						placed.add(b);
					}
					placed.add(r.quit);
					placed.add(r.logo);
					placed.add(r.footer);
					placed.add(r.pill);
					placed.add(r.toggle);
					for (Box b : r.icons) {
						placed.add(b);
					}
					for (Box card : new Box[] {r.news, r.rewards}) {
						if (card != null && card.shown()) {
							placed.add(card);
						}
					}
					if (r.railVisible) {
						placed.add(new Box(r.railX, r.railY, r.railW, r.railH, 1, true));
					}
					List<Box> added = new ArrayList<>();
					if (r.discord.shown()) {
						added.add(r.discord);
						assertTrue(r.rewards.shown() && r.discord.bottom() <= r.rewards.y(), "the Discord card sits above Daily rewards " + at);
					}
					if (r.showcase.shown()) {
						added.add(r.showcase);
					}
					for (Box b : r.externals) {
						added.add(b);
					}
					for (Box a : added) {
						assertTrue(a.x() >= 0 && a.y() >= 0 && a.right() <= window[0] && a.bottom() <= window[1], "on screen " + at);
						for (Box b : placed) {
							assertFalse(a.overlaps(b), a + " overlaps " + b + " " + at);
						}
					}
					for (int i = 0; i < added.size(); i++) {
						for (int j = i + 1; j < added.size(); j++) {
							assertFalse(added.get(i).overlaps(added.get(j)), added.get(i) + " overlaps " + added.get(j) + " " + at);
						}
					}
				}
			}
		}
	}

	@Test
	void libraryStaysRightBeforeUtilitiesWithOtherModsButtonsBeforeThem() {
		Input in = input(711, 400, 2.7F, 120, 0);
		in.icons = 4;
		in.tailIcons = 2;
		in.externals = 1;
		Result r = MenuGeometryOld.compute(in);
		int gap = MenuGeometryOld.scaled(MenuGeometryOld.TOP_GAP, r.scale(Part.TOP_RIGHT));
		Box settings = r.icons[1];
		Box library = r.icons[2];
		Box utilities = r.icons[3];
		assertEquals(1, r.externals.length);
		assertEquals(settings.right() + gap, r.externals[0].x(), "other mods' button after Settings");
		assertEquals(r.externals[0].right() + gap, library.x(), "then Library");
		assertEquals(library.right() + gap, utilities.x(), "Library right before Utilities");
		assertTrue(r.pill.x() >= r.toggle.right() + MenuGeometryOld.CLEAR, "the account clear of the switch");
	}

	@Test
	void theNewPartsShowInAnOrdinaryWindow() {
		Input in = input(711, 400, 2.7F, 120, 0);
		in.buttons = 6;
		in.discord = true;
		in.showcase = true;
		in.externals = 2;
		Result r = MenuGeometryOld.compute(in);
		assertTrue(r.discord.shown());
		assertEquals(MenuGeometryOld.DISCORD_H, r.discord.h());
		assertTrue(r.showcase.shown());
		assertEquals(MenuGeometryOld.SHOW_W, r.showcase.w());
		assertEquals(2, r.externals.length);
		// Other mods' buttons: inside the top-right row, after Settings and before Utilities (still last), as large as its
		// icons and one gap apart, as if they were its own.
		Box first = r.externals[0];
		Box last = r.externals[1];
		Box settings = r.icons[2];
		Box utilities = r.icons[3];
		assertEquals(r.pill.y(), first.y(), "in the top-right row");
		assertEquals(r.icons[0].w(), first.w());
		assertEquals(r.icons[0].h(), first.h());
		int gap = MenuGeometryOld.scaled(MenuGeometryOld.TOP_GAP, r.scale(Part.TOP_RIGHT));
		assertEquals(settings.right() + gap, first.x(), "right after Settings");
		assertEquals(first.right() + gap, last.x(), "in the order found, left to right");
		assertEquals(last.right() + gap, utilities.x(), "Utilities right after them");
		assertTrue(r.pill.x() >= r.toggle.right() + MenuGeometryOld.CLEAR, "the account clear of the switch");
		// The showcase keeps the bottom left to itself, where it is without them.
		Input noExternals = input(711, 400, 2.7F, 120, 0);
		noExternals.buttons = 6;
		noExternals.discord = true;
		noExternals.showcase = true;
		Result n = MenuGeometryOld.compute(noExternals);
		assertEquals(n.showcase, r.showcase);
		assertEquals(n.icons[3], r.icons[3], "Utilities keeps its corner");
		assertEquals(r.scale(Part.TOP_RIGHT), n.scale(Part.TOP_RIGHT), 0.0001F, "the row isn't made smaller for them");
		assertEquals(n.pill.x() - 2 * (first.w() + gap), r.pill.x(), "the rest of the row makes room for them");
		assertEquals(n.bounds(Part.TOP_RIGHT).right(), r.bounds(Part.TOP_RIGHT).right());
		// Without the new parts, nothing changes for the rest of the menu.
		Input plain = input(711, 400, 2.7F, 120, 0);
		plain.buttons = 6;
		Result p = MenuGeometryOld.compute(plain);
		assertEquals(p.news, r.news);
		assertEquals(p.rewards, r.rewards);
		assertEquals(0, p.externals.length);
		assertEquals(null, p.discord);
		assertEquals(null, p.showcase);
	}

	@Test
	void otherModsButtonsNeverReachTheSwitch() {
		// A narrow window and many mods: as many as fit stay, the rest are left off; the row keeps its size and Utilities its
		// corner, and the account pill never comes within CLEAR of the switch.
		for (int width : new int[] {320, 427, 480, 640, 960}) {
			Input in = input(width, 240, 2.0F, 60, 0);
			in.externals = 12;
			Result r = MenuGeometryOld.compute(in);
			Result plain = MenuGeometryOld.compute(input(width, 240, 2.0F, 60, 0));
			String at = "width " + width;
			assertEquals(plain.icons[3], r.icons[3], at);
			assertEquals(plain.scale(Part.TOP_RIGHT), r.scale(Part.TOP_RIGHT), 0.0001F, at);
			assertTrue(r.pill.x() >= r.toggle.right() + MenuGeometryOld.CLEAR || r.externals.length == 0, "the account clear of the switch at " + at);
			assertTrue(r.externals.length <= 12);
			for (Box b : r.externals) {
				assertTrue(b.x() >= r.icons[2].right() && b.right() <= r.icons[3].x(), b + " between Settings and Utilities at " + at);
			}
			// One more would have reached the switch.
			if (r.externals.length < 12) {
				int step = r.icons[3].x() - r.icons[2].x();
				assertTrue(r.pill.x() - step < r.toggle.right() + MenuGeometryOld.CLEAR, "as many as fit at " + at);
			}
		}
		assertEquals(0, MenuGeometryOld.externalsThatFit(3, 0, 600, 40, 13, 3, 10), "none without the row's own icons");
		assertEquals(2, MenuGeometryOld.externalsThatFit(2, 4, 600, 40, 13, 3, 10));
	}

	@Test
	void fittingCapsTheLargestPartsFirst() {
		// Room for a sum of 3.5: the 2.0 and the 1.8 give way to 1.25 together; the 0.5 keeps its size.
		float[] fitted = MenuGeometryOld.fit(new float[] {2.0F, 1.8F, 0.5F}, 0.5F, s -> s[0] + s[1] + s[2] <= 3.0F);
		assertArrayEquals(new float[] {1.25F, 1.25F, 0.5F}, fitted, 0.0001F);
		assertArrayEquals(new float[] {1.0F, 2.0F}, MenuGeometryOld.fit(new float[] {1.0F, 2.0F}, 0.5F, s -> true), "fits as asked");
		assertArrayEquals(new float[] {1.0F, 1.0F}, MenuGeometryOld.fit(new float[] {1.0F, 2.0F}, 0.5F, s -> false), "never under 100 %");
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

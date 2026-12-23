package com.flintclient.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.module.social.FriendsClient.Notice;
import org.junit.jupiter.api.Test;

/** Flint's one toast: one size, human words, the lead and the dot on whole, even pixels. */
class NoticeCardTest {
	@Test
	void everyToastFillsOneSlotWithTheSameGap() {
		// 52 units and the 12 above it: two of Minecraft's 32-unit toast slots, so the gap between two toasts is the margin.
		assertEquals(64F, NoticeCard.HEIGHT + NoticeStyle.TOP, "two 32-unit toast slots, exactly");
		assertEquals(NoticeStyle.MARGIN, NoticeStyle.TOP, "the gap between toasts is their right margin");
		// The lead sits as far from the left edge as from the top and bottom.
		assertEquals(NoticeCard.PAD, (NoticeCard.HEIGHT - NoticeCard.LEAD) / 2);
	}

	@Test
	void theSizeFollowsTheGuiScaledScreen() {
		// 21 % of the GUI-scaled width, from 184 to 200 units (owner 12-21: smaller): Auto GUI scale at 854x480 (2), 1280x720 (3), 1920x1080 (4).
		assertEquals(184F, NoticeCard.widthUnits(427), "854x480 at Auto: 184 units, 43 % of the screen");
		assertEquals(184F, NoticeCard.widthUnits(1280 / 3F));
		assertEquals(184F, NoticeCard.widthUnits(480), "1080p at Auto: 38 %");
		assertEquals(184F, NoticeCard.widthUnits(960), "1080p at GUI scale 2: one width everywhere (fit review 12-22)");
		assertEquals(184F, NoticeCard.widthUnits(720));
		// Every screen gets the slim one-slot card (owner 12-21), two at most (fit review 12-22).
		assertTrue(NoticeCard.compact(240), "854x480 at Auto");
		assertTrue(NoticeCard.compact(270), "1080p at Auto");
		assertTrue(NoticeCard.compact(540), "1080p at GUI scale 2");
		assertEquals(32, NoticeCard.slotUnits(true), "one 32-unit toast slot");
		assertEquals(64, NoticeCard.slotUnits(false), "two 32-unit toast slots");
		assertEquals(2, NoticeCard.maxShown(true));
		assertEquals(2, NoticeCard.maxShown(false));
		assertEquals(NoticeCard.COMPACT_PAD, (NoticeCard.COMPACT_HEIGHT - NoticeCard.COMPACT_LEAD) / 2, "the compact lead as far from every edge");
	}

	@Test
	void toastsAreSizedFromTheWindowNotTheGuiScale() {
		// Whole pixels per unit from the window's height (as Flint's menus), capped at about a third of its width.
		assertEquals(2, NoticeCard.toastPixels(1024, 768), "1024x768: 368 px, 36 % (was 552 px at Auto's GUI 3)");
		assertEquals(2, NoticeCard.toastPixels(1366, 768));
		assertEquals(2, NoticeCard.toastPixels(1920, 1080), "1080p: 368 px");
		assertEquals(3, NoticeCard.toastPixels(2560, 1440));
		assertEquals(4, NoticeCard.toastPixels(3840, 2160), "4K at any GUI scale, GUI 1 included");
		assertEquals(3, NoticeCard.toastPixels(5120, 1440), "32:9 goes by its height");
		assertEquals(2, NoticeCard.toastPixels(1080, 1920), "portrait: a third of the width, not its tall height");
		assertEquals(2, NoticeCard.toastPixels(854, 480), "small windows stay legible");
		assertEquals(1, NoticeCard.toastPixels(0, 0));
		for (int[] size : new int[][] {{1024, 768}, {1920, 1080}, {2560, 1440}, {3840, 2160}, {1080, 1920}, {3440, 1440}, {1280, 1024}}) {
			int px = NoticeCard.toastPixels(size[0], size[1]);
			assertTrue(NoticeCard.MIN_WIDTH * px <= size[0] * 0.37F, "about a third of " + size[0] + "x" + size[1] + " at most");
		}
	}

	@Test
	void toastsThatWaitedComeBackOneAtATime() {
		// The first comes on at once; the next only RELEASE_MILLIS later, whatever piled up meanwhile.
		assertTrue(NoticeCard.turn(0, 5_000));
		assertFalse(NoticeCard.turn(5_000, 5_000));
		assertFalse(NoticeCard.turn(5_000, 5_000 + NoticeCard.RELEASE_MILLIS - 1));
		assertTrue(NoticeCard.turn(5_000, 5_000 + NoticeCard.RELEASE_MILLIS));
		// Three held cards released by a gate polled every frame (60 fps): at 0, 250 and 500 ms, never two in one frame.
		long last = 0;
		java.util.List<Long> came = new java.util.ArrayList<>();
		int waiting = 3;
		for (long t = 1_000; t < 2_000 && waiting > 0; t += 16) {
			if (NoticeCard.turn(last, t)) {
				last = t;
				came.add(t);
				waiting--;
			}
		}
		assertEquals(3, came.size());
		assertTrue(came.get(1) - came.get(0) >= NoticeCard.RELEASE_MILLIS && came.get(1) - came.get(0) < NoticeCard.RELEASE_MILLIS + 16);
		assertTrue(came.get(2) - came.get(1) >= NoticeCard.RELEASE_MILLIS);
		// A clock that jumped back (a long sleep, a changed system clock) doesn't hold toasts for ever.
		assertTrue(NoticeCard.turn(500_000, 1_000));
		assertEquals(2, NoticeCard.maxShown(true));
	}

	@Test
	void aFaultSaysWhatHappenedInWords() {
		NoticeCard card = NoticeCard.note("Zoom turned off · " + NoticeCard.PROBLEM);
		assertEquals("Zoom turned off", card.titleText());
		assertEquals("It ran into a problem", card.lineText());
		assertTrue(card.warns());
		assertFalse(NoticeCard.note("Backed up New World").warns());
		assertEquals("", NoticeCard.note("Backed up New World").lineText());
		assertEquals("Joining Hypixel", NoticeCard.note("Quick Play · Joining Hypixel").lineText());
	}

	@Test
	void aFriendRequestSaysHowToAnswerIt() {
		Notice request = Notice.of(Notice.Kind.REQUEST, "Fernhollow", null, 1);
		NoticeCard card = new NoticeCard(request, "Right Shift");
		assertEquals("Fernhollow", card.titleText());
		assertEquals("Wants to be friends", card.lineText());
		assertEquals("Right Shift", card.chipText(), "the answer key as a keycap chip");
		assertEquals("Flint menu", new NoticeCard(request, null).chipText());
		assertEquals("", new NoticeCard(Notice.of(Notice.Kind.MESSAGE, "Kestrel", null, 1), "Right Shift").chipText());
		assertEquals("Sent you a message", new NoticeCard(Notice.of(Notice.Kind.MESSAGE, "Kestrel", null, 1), "Right Shift").lineText());
	}

	@Test
	void theHintWritesTheKeyOut() {
		NoticeCard hint = NoticeCard.hint("RIGHT_SHIFT");
		assertTrue(hint.isHint());
		assertEquals("Flint menu", hint.titleText());
		assertEquals("", hint.lineText(), "one row: Flint menu and its key");
		assertEquals("Right Shift", hint.chipText());
		assertEquals("Open it from the pause menu", NoticeCard.hint(null).lineText());
		assertEquals("", NoticeCard.hint(null).chipText());
	}

	/** Width in units by the faces' design advances (the files the game draws), a little wider for hinting. */
	private static final NoticeCard.Measure DESIGN = (face, text) -> {
		FontMetrics metrics = FontMetrics.of(face.fontFile());
		float em = 0;
		for (int cp : text.codePoints().toArray()) {
			em += FontMetrics.advanceEm(metrics, cp);
		}
		return em * face.size() * 1.04F;
	};

	@Test
	void noCardCutsItsWordsShortAtAnyWidth() {
		// Audit r8 P1-1: at 1280x720 GUI 2 (a 192-unit tall card) the request read "Fernhollow wants to be f…".
		java.util.List<NoticeCard> cards = java.util.List.of(
			new NoticeCard(Notice.of(Notice.Kind.REQUEST, "Fernhollow_Builds", null, 1), "Right Shift"),
			new NoticeCard(Notice.of(Notice.Kind.MESSAGE, "Fernhollow_Builds", null, 1), "Right Shift"),
			new NoticeCard(Notice.of(Notice.Kind.ONLINE, "Fernhollow_Builds", null, 1), "Right Shift"),
			new NoticeCard(Notice.of(Notice.Kind.ACCEPTED, "Fernhollow_Builds", null, 1), "Right Shift"),
			NoticeCard.hint("RIGHT_SHIFT"),
			NoticeCard.note("Toggle Sneak turned off · " + NoticeCard.PROBLEM),
			NoticeCard.note("Toggle Sneak and 2 more turned off · " + NoticeCard.PROBLEMS),
			NoticeCard.note("Backed up · The Long Survival World Of Ours"));
		for (NoticeCard card : cards) {
			for (float width : new float[] {160, 176, 184, 192, 200, 205, 240}) { // 160: Minecraft's toast column, beside a vanilla toast
				for (boolean compact : new boolean[] {true, false}) {
					float room = NoticeCard.textRoom(width, compact);
					java.util.List<NoticeCard.RowSpec> rows = card.rows(width, compact, DESIGN);
					assertFalse(rows.isEmpty());
					for (NoticeCard.RowSpec row : rows) {
						float w = DESIGN.width(row.face(), row.text()) + (row.tail() != null ? DESIGN.width(row.tailFace(), row.tail()) : 0)
							+ (row.chip() != null ? NoticeCard.chipUnits(row.chip(), DESIGN) : 0);
						assertTrue(w <= room, "'" + card.titleText() + "' at " + width + (compact ? " compact" : " tall") + ": row '"
							+ row.text() + (row.tail() != null ? row.tail() : "") + "' is " + w + " of " + room + " units");
					}
					float h = NoticeCard.heightFor(NoticeCard.rowsHeight(rows), compact);
					assertEquals(0, Math.round(h + NoticeCard.top(compact)) % 32, "a card fills whole 32-unit toast slots");
				}
			}
		}
		// Owner 12-21: two rows at most on the card's own widths, the name over "Wants to be friends" with the key chip beside it;
		// the menu hint and a short notice ("Address copied") one row.
		NoticeCard request = cards.get(0);
		for (float width : new float[] {184, 200}) {
			java.util.List<NoticeCard.RowSpec> rows = request.rows(width, true, DESIGN);
			assertEquals(2, rows.size(), "request at " + width + ": " + rows);
			assertTrue(rows.stream().anyMatch(r -> "Right Shift".equals(r.chip())), "the key chip on one of the two rows");
			assertEquals(1, NoticeCard.hint("RIGHT_SHIFT").rows(width, true, DESIGN).size());
			assertEquals(1, NoticeCard.note("Address copied").rows(width, true, DESIGN).size());
			assertEquals(28F, NoticeCard.heightFor(NoticeCard.rowsHeight(rows), true), "one slim slot");
		}
	}

	@Test
	void theLeadAndTheDotLandOnWholeEvenPixels() {
		for (float scale : new float[] {1, 1.5F, 2, 2.5F, 3, 4, 5, 6}) {
			int face = NoticeCard.leadPx(scale);
			assertEquals(0, face % 8, "the face on whole skin pixels at GUI scale " + scale);
			int dot = NoticeCard.dotPx(face);
			assertEquals(0, dot % 2, "an even dot at GUI scale " + scale);
			assertTrue(dot >= 4 && dot <= face / 2, "a corner dot, not a blob, at GUI scale " + scale);
		}
	}
}

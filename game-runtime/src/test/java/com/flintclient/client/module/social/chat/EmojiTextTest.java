package com.flintclient.client.module.social.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The chat's emoji: the app's list in the game, text split into emoji and text, and text left as text when there's no picture. */
class EmojiTextTest {
	private static final String GRIN = "\uD83D\uDE00";
	private static final String THUMBS = "\uD83D\uDC4D";
	private static final String MEDIUM = "\uD83C\uDFFD";
	private static final String FAMILY = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67\u200D\uD83D\uDC66";
	private static final String US = "\uD83C\uDDFA\uD83C\uDDF8";
	private static final String KEYCAP_1 = "1\uFE0F\u20E3";

	private static List<EmojiText.Run> runs(String text) {
		return EmojiText.runs(text, EmojiData.get());
	}

	@Test
	void theGameHasTheAppsList() {
		EmojiData data = EmojiData.get();
		assertEquals(1870, data.size(), "the same 1870 emoji as app/src/data/emoji.json");
		assertEquals(EmojiData.GROUPS, data.groups(), "the app's nine groups, in order");
		assertEquals(GRIN, data.group("smileys_emotion").get(0).emoji(), "in the app's order");
		for (EmojiData.Emoji e : data.all()) {
			assertTrue(e.cell() >= 0, "every emoji has a picture: " + e.name());
			for (int c : e.tonedCells()) {
				assertTrue(c >= 0, "every toned form has a picture: " + e.name());
			}
		}
	}

	@Test
	void textIsSplitIntoEmojiAndText() {
		List<EmojiText.Run> r = runs("hi " + GRIN + "!");
		assertEquals(3, r.size());
		assertEquals("hi ", r.get(0).text());
		assertFalse(r.get(0).emoji());
		assertEquals(GRIN, r.get(1).text());
		assertTrue(r.get(1).emoji());
		assertEquals(EmojiData.get().cell(GRIN), r.get(1).cell());
		assertEquals("!", r.get(2).text());
		assertEquals(List.of(new EmojiText.Run("plain text", -1)), runs("plain text"), "no emoji: one text run");
		assertEquals(List.of(), runs(""));
	}

	@Test
	void theLongestSequenceWins() {
		assertEquals(1, runs(FAMILY).size(), "a family is one picture, not four people");
		assertTrue(runs(FAMILY).get(0).emoji());
		List<EmojiText.Run> toned = runs(THUMBS + MEDIUM);
		assertEquals(1, toned.size(), "a toned hand is one picture");
		assertTrue(toned.get(0).cell() != EmojiData.get().cell(THUMBS), "the toned picture, not the yellow one");
		assertEquals(1, runs(US).size(), "a flag");
		assertTrue(runs(US).get(0).emoji());
		assertEquals(2, runs(US + US).size(), "two flags side by side");
		assertEquals(1, runs(KEYCAP_1).size(), "a keycap");
		assertTrue(runs(KEYCAP_1).get(0).emoji());
		assertEquals("1", runs("1").get(0).text(), "a digit stays a digit");
		assertFalse(runs("1").get(0).emoji());
	}

	@Test
	void aSelectorAfterAnEmojiBelongsToIt() {
		List<EmojiText.Run> r = runs("\u2764\uFE0F ok");
		assertTrue(r.get(0).emoji(), "a red heart with VS16");
		assertEquals("\u2764\uFE0F", r.get(0).text());
		assertEquals(" ok", r.get(1).text());
	}

	@Test
	void textByDefaultStaysText() {
		assertFalse(runs("\u00A9 2026").get(0).emoji(), "© without VS16 is text");
		assertTrue(runs("\u00A9\uFE0F").get(0).emoji(), "©️ with VS16 is the emoji");
		assertTrue(runs("\u2B50").get(0).emoji(), "⭐ is an emoji by default");
	}

	@Test
	void whatTheAtlasHasNoPictureOfStaysText() {
		// U+1FAFF is not an emoji (unassigned); a ZWJ sequence nobody made falls back to its known parts.
		String unknown = new String(Character.toChars(0x1FAFF));
		List<EmojiText.Run> r = runs("a" + unknown + "b");
		assertEquals(1, r.size());
		assertFalse(r.get(0).emoji(), "drawn as text, never dropped");
		assertEquals("a" + unknown + "b", r.get(0).text());
		List<EmojiText.Run> made = runs(GRIN + "\u200D" + GRIN);
		assertTrue(made.get(0).emoji());
		assertEquals(GRIN, made.get(0).text());
		StringBuilder joined = new StringBuilder();
		for (EmojiText.Run run : made) {
			joined.append(run.text());
		}
		assertEquals(GRIN + "\u200D" + GRIN, joined.toString(), "nothing lost");
		assertEquals(-1, EmojiData.get().cell("not an emoji"));
	}

	@Test
	void anEmptyListShowsEverythingAsText() {
		EmojiData none = EmojiData.parse("");
		assertEquals(List.of(new EmojiText.Run(GRIN + " hi", -1)), EmojiText.runs(GRIN + " hi", none));
		EmojiData small = EmojiData.parse("# notes\nsmileys_emotion\t" + GRIN + "\tgrinning face\tsmile happy\t7\nbroken line\n");
		assertEquals(1, small.size(), "malformed lines are skipped");
		assertEquals(7, small.cell(GRIN));
		assertEquals(7, EmojiText.runs(GRIN, small).get(0).cell());
	}

	@Test
	void onlyEmojiAreDrawnBig() {
		assertEquals(1, EmojiText.emojiOnly(GRIN));
		assertEquals(3, EmojiText.emojiOnly(GRIN + " " + GRIN + GRIN));
		assertEquals(0, EmojiText.emojiOnly(GRIN + GRIN + GRIN + GRIN), "four is a message");
		assertEquals(0, EmojiText.emojiOnly("ok " + GRIN));
		assertEquals(0, EmojiText.emojiOnly(""));
	}

	@Test
	void theLimitCountsCodePoints() {
		assertEquals(7, EmojiText.codePoints(FAMILY), "as the server counts");
		assertTrue(EmojiText.fits(GRIN.repeat(1000)), "1000 emoji fit (4000 bytes)");
		assertFalse(EmojiText.fits(GRIN.repeat(1001)));
		assertFalse(EmojiText.fits("   "));
	}

	@Test
	void shortcodesBecomeEmoji() {
		assertEquals(THUMBS + " ok", EmojiText.shortcodes(":thumbs_up: ok", 0));
		assertEquals(THUMBS + MEDIUM, EmojiText.shortcodes(":thumbs_up:", 3), "in the player's tone");
		assertEquals("at 10:30: done :nope:", EmojiText.shortcodes("at 10:30: done :nope:", 0), "unknown ones stay as typed");
		assertEquals("no colons", EmojiText.shortcodes("no colons", 0));
	}

	@Test
	void searchFindsAsTheAppDoes() {
		EmojiData data = EmojiData.get();
		List<EmojiData.Emoji> found = data.search("thu u", 10);
		assertFalse(found.isEmpty());
		assertEquals(THUMBS, found.get(0).emoji(), "\"thu u\" finds thumbs up first");
		assertEquals(GRIN, data.search(":grinning face:", 5).get(0).emoji(), "the name itself first; colons ignored");
		assertTrue(data.search("zzzzqqq", 10).isEmpty());
		assertTrue(data.search("", 10).isEmpty());
		assertTrue(data.search("face", 5).size() <= 5);
	}

	@Test
	void skinTonesGoWhereTheAppPutsThem() {
		EmojiData data = EmojiData.get();
		EmojiData.Emoji thumbs = data.of(THUMBS);
		assertNotNull(thumbs);
		assertTrue(thumbs.tones());
		assertEquals(THUMBS, EmojiData.shown(thumbs, 0));
		assertEquals(THUMBS + MEDIUM, EmojiData.shown(thumbs, 3));
		EmojiData.Emoji grin = data.of(GRIN);
		assertNotNull(grin);
		assertEquals(GRIN, EmojiData.shown(grin, 3), "a face takes no tone");
		assertEquals(thumbs, data.of(THUMBS + MEDIUM), "a toned form belongs to its emoji");
		assertEquals(thumbs, data.byName(":thumbs_up:"));
	}

	@Test
	void recentsAndToneAreKept(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		EmojiPrefs.useFolder(dir);
		try {
			assertEquals(0, EmojiPrefs.tone());
			assertEquals(List.of(), EmojiPrefs.recents());
			EmojiPrefs.setTone(4);
			EmojiPrefs.use(THUMBS + MEDIUM);
			EmojiPrefs.use(GRIN);
			EmojiPrefs.use(THUMBS);
			assertEquals(List.of(THUMBS, GRIN), EmojiPrefs.recents(), "newest first, untoned, once");
			EmojiPrefs.useFolder(dir);
			assertEquals(4, EmojiPrefs.tone(), "read back from the file");
			assertEquals(List.of(THUMBS, GRIN), EmojiPrefs.recents());
			Files.writeString(dir.resolve("flint-emoji.txt"), "9\n\n" + GRIN + "\n" + GRIN + "\n");
			EmojiPrefs.useFolder(dir);
			assertEquals(0, EmojiPrefs.tone(), "a bad tone is the default");
			assertEquals(List.of(GRIN), EmojiPrefs.recents());
			List<String> many = new java.util.ArrayList<>();
			for (int i = 0; i < 40; i++) {
				many.add("e" + i);
			}
			List<String> list = List.of();
			for (String e : many) {
				list = EmojiPrefs.push(list, e, EmojiPrefs.RECENT_MAX);
			}
			assertEquals(EmojiPrefs.RECENT_MAX, list.size());
			assertEquals("e39", list.get(0));
		} finally {
			EmojiPrefs.useFolder(null);
		}
	}
}

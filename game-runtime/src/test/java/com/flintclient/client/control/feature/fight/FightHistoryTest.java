package com.flintclient.client.control.feature.fight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Fight Progress's history: what it keeps, how it compares your last fights with the ones before, and its file. */
class FightHistoryTest {
	@TempDir
	Path dir;

	private FightHistory history() {
		Path file = dir.resolve(FightHistory.FILE);
		return new FightHistory(() -> file, Runnable::run);
	}

	private static FightReport fight(boolean won, int landed, int taken, int best, int theirBest, int followUps, int resets, int rhythmMs) {
		return new FightReport(1, true, "Foe", won, 12_000, landed, taken, best, theirBest, FightReport.YOURS, followUps, resets, 210, 60, 8.5F,
			0.12F, rhythmMs, new float[0], new byte[0]);
	}

	private List<String> fileLines() throws IOException {
		return Files.readAllLines(dir.resolve(FightHistory.FILE), StandardCharsets.UTF_8).stream().filter(l -> !l.startsWith("#"))
			.collect(Collectors.toList());
	}

	@Test
	void theLastTenAreComparedWithTheTenBefore() {
		FightHistory h = history();
		for (int i = 0; i < 10; i++) {
			h.record(fight(i < 3, 8, 7, 3, 2, 6, 1, 820), 1000L + i);
		}
		for (int i = 0; i < 10; i++) {
			h.record(fight(i < 7, 10, 5, 5, 2, 6, 5, 610), 2000L + i);
		}
		FightHistory.Summary s = h.summary();
		assertEquals(20, s.total);
		assertEquals(10, s.recent);
		assertEquals(10, s.before);
		assertEquals(7, s.wins);
		assertEquals(3, s.winsBefore);
		assertEquals(50 / 60F, s.resets, 1e-4);
		assertEquals(10 / 60F, s.resetsBefore, 1e-4);
		assertEquals(5F, s.combo, 1e-4);
		assertEquals(3F, s.comboBefore, 1e-4);
		assertEquals(610, s.rhythmMs);
		assertEquals(820, s.rhythmMsBefore);
		assertEquals(2F, s.trade, 1e-4);
		assertEquals(8 / 7F, s.tradeBefore, 1e-4);
		assertEquals(12, s.spreadPct);
		assertEquals(20, s.bars.length);
		assertEquals(1 / 6F, s.bars[0], 1e-4);
		assertEquals(5 / 6F, s.bars[19], 1e-4);
		assertTrue(s.barsWon[10]);
		assertFalse(s.barsWon[19]);
		assertEquals(1000L, s.since);
		assertEquals(2009L, s.latest);
	}

	@Test
	void theFocusIsTheHabitMostFightsPointTo() {
		FightHistory h = history();
		// Sprint resets under half the follow-ups: the sprint habit, in 6 of the last 10.
		for (int i = 0; i < 6; i++) {
			h.record(fight(false, 8, 8, 3, 3, 6, 1, 600), i);
		}
		// Their longer combos: 3 fights.
		for (int i = 0; i < 3; i++) {
			h.record(fight(false, 8, 8, 2, 5, 6, 5, 600), 10 + i);
		}
		h.record(fight(true, 9, 2, 6, 1, 6, 6, 560), 20);
		FightHistory.Summary s = h.summary();
		assertEquals(FightReport.FOCUS_SPRINT, s.focus);
		assertEquals(6, s.focusFights);
		assertEquals("Reset your sprint after each hit", FightReport.focusName(s.focus));
	}

	@Test
	void oneFightIsNoPattern() {
		FightHistory h = history();
		h.record(fight(false, 8, 8, 3, 3, 6, 1, 600), 1);
		h.record(fight(true, 9, 2, 6, 1, 6, 6, 560), 2);
		assertEquals(FightReport.FOCUS_NONE, h.summary().focus);
		// Too few fights before them to compare with.
		assertEquals(0, h.summary().before);
		assertEquals(-1F, h.summary().resetsBefore);
	}

	@Test
	void fightsWithoutFollowUpsSayNothingAboutResets() {
		FightHistory h = history();
		h.record(fight(true, 3, 0, 3, 0, 2, 0, -1), 1);
		FightHistory.Summary s = h.summary();
		assertEquals(-1F, s.resets);
		assertEquals(-1F, s.bars[0]);
		assertEquals(-1, s.rhythmMs);
		// No hit taken: the hits landed stand alone.
		assertEquals(3F, s.trade, 1e-4);
	}

	@Test
	void anEmptyHistorySaysSo() {
		FightHistory.Summary s = history().summary();
		assertEquals(0, s.total);
		assertEquals(0, s.recent);
		assertEquals(-1F, s.resets);
		assertEquals(-1F, s.combo);
		assertEquals(0, s.bars.length);
		assertEquals(FightReport.FOCUS_NONE, s.focus);
	}

	@Test
	void fightsAreKeptOnDiskAndReadBack() throws IOException {
		FightHistory h = history();
		h.record(fight(true, 11, 4, 5, 2, 9, 6, 540), 1_765_000_000_000L);
		h.record(fight(false, 6, 9, 2, 4, 4, 1, 900), 1_765_000_100_000L);
		assertEquals(2, fileLines().size());

		FightHistory again = history();
		again.load();
		assertTrue(again.loaded());
		assertEquals(2, again.size());
		FightHistory.Summary s = again.summary();
		assertEquals(1, s.wins);
		assertEquals(7 / 13F, s.resets, 1e-4);
		assertEquals(1_765_000_000_000L, s.since);
		assertEquals(720, s.rhythmMs);
		assertEquals(17 / 13F, s.trade, 1e-4);
	}

	@Test
	void aLineRoundTrips() {
		FightHistory.Entry e = FightHistory.Entry.of(fight(true, 11, 4, 5, 2, 9, 6, 540), 42);
		FightHistory.Entry back = FightHistory.Entry.parse(e.line());
		assertEquals(e.line(), back.line());
		assertEquals(8.5F, back.cps, 1e-4);
		assertEquals(12, back.spreadPct);
		assertTrue(back.player);
		assertTrue(back.won);
	}

	@Test
	void damagedLinesAreSkipped() throws IOException {
		FightHistory.Entry good = FightHistory.Entry.of(fight(true, 11, 4, 5, 2, 9, 6, 540), 42);
		Files.write(dir.resolve(FightHistory.FILE), ("# header\nnot a fight\n1\t2\t3\n" + good.line() + "\n12\t3\t-5\t0\t0\t0\t0\t0\t0\t0\t0\t0\n"
			+ "12\t3\t5\t0\t0\t0\t2\t3\t0\t0\t0\t0\n").getBytes(StandardCharsets.UTF_8));
		assertNull(FightHistory.Entry.parse("12\t3\t5\t0\t0\t0\t2\t3\t0\t0\t0\t0"), "more resets than follow-ups");
		FightHistory h = history();
		h.load();
		assertEquals(1, h.size());
	}

	@Test
	void theFileIsCutBackToTheNewestFights() throws IOException {
		FightHistory h = history();
		int n = FightHistory.REWRITE_AT + 5;
		for (int i = 0; i < n; i++) {
			h.record(fight(true, 5, 3, 3, 1, 4, 2, 600 + i), i);
		}
		assertEquals(FightHistory.KEEP, h.size());
		List<String> lines = fileLines();
		assertTrue(lines.size() <= FightHistory.REWRITE_AT, "the file stays bounded: " + lines.size());
		FightHistory again = history();
		again.load();
		assertEquals(Math.min(FightHistory.KEEP, lines.size()), again.size());
		// The newest fight is the last one kept.
		assertEquals(n - 1, again.summary().latest);
	}

	@Test
	void startingOverForgetsEverything() throws IOException {
		FightHistory h = history();
		h.record(fight(true, 5, 3, 3, 1, 4, 2, 600), 1);
		h.record(fight(true, 5, 3, 3, 1, 4, 2, 600), 2);
		int before = h.revision();
		h.clear();
		assertTrue(h.revision() > before);
		assertEquals(0, h.size());
		assertFalse(Files.exists(dir.resolve(FightHistory.FILE)));
		h.record(fight(false, 2, 6, 1, 4, 3, 0, 700), 3);
		assertEquals(1, fileLines().size());
		FightHistory again = history();
		again.load();
		assertEquals(1, again.size());
	}

	@Test
	void theFocusFollowsTheTipsOrder() {
		assertEquals(FightReport.FOCUS_SPRINT, fight(true, 8, 2, 4, 1, 6, 2, 900).focus());
		assertEquals(FightReport.FOCUS_COMBOS, fight(false, 8, 9, 2, 5, 6, 5, 600).focus());
		assertEquals(FightReport.FOCUS_RHYTHM, fight(true, 8, 2, 4, 1, 6, 5, 900).focus());
		assertEquals(FightReport.FOCUS_NONE, fight(true, 8, 2, 4, 1, 6, 5, 600).focus());
		assertEquals(FightReport.focusName(FightReport.FOCUS_SPRINT), fight(true, 8, 2, 4, 1, 6, 2, 900).tip()[0]);
	}
}

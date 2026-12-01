package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class LyricsTest {
	@Test
	void timedLinesInOrderAndTheOneSungNow() {
		List<Lyrics.Line> lines = Lyrics.parse("{\"syncedLyrics\":\"[00:12.50] Second\\n[00:01.00] First\\n[01:02.25][01:30.00] Chorus\\nno time\"}");
		assertEquals(4, lines.size());
		assertEquals("First", lines.get(0).text());
		assertEquals(1_000, lines.get(0).atMs());
		assertEquals(12_500, lines.get(1).atMs());
		assertEquals(62_250, lines.get(2).atMs());
		assertEquals(-1, Lyrics.at(lines, 500));
		assertEquals(0, Lyrics.at(lines, 1_000));
		assertEquals(1, Lyrics.at(lines, 20_000));
		assertEquals(3, Lyrics.at(lines, 200_000));
	}

	@Test
	void plainOrMissingLyricsHaveNoLines() {
		assertTrue(Lyrics.parse("{\"plainLyrics\":\"words\",\"syncedLyrics\":null}").isEmpty());
		assertTrue(Lyrics.parse("not json").isEmpty());
		assertEquals(-1, Lyrics.time("ab:cd"));
	}
}

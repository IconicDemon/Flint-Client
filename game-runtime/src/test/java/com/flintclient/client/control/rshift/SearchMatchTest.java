package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SearchMatchTest {
	private static int rank(String name, String rest, String typed) {
		return new SearchMatch(name, rest).rank(SearchMatch.query(typed));
	}

	@Test
	void ranksTheNameBeforeTheSettings() {
		assertEquals(SearchMatch.WHOLE_NAME, rank("FPS", "Frames per second", "fps"));
		assertEquals(SearchMatch.NAME_START, rank("Keystrokes", "Shows WASD", "key"));
		assertEquals(SearchMatch.NAME_WORD, rank("Armor Status", "Durability", "status"));
		assertEquals(SearchMatch.IN_NAME, rank("Keystrokes", "", "stroke"));
		assertEquals(SearchMatch.ELSEWHERE, rank("Zoom", "Smooth camera when zooming", "camera"));
		assertTrue(rank("Keystrokes", "", "key") < rank("Zoom", "key to hold", "key"));
	}

	@Test
	void forgivesASlip() {
		assertEquals(SearchMatch.TYPO, rank("Keystrokes", "", "keystokes"));
		assertEquals(SearchMatch.TYPO, rank("Crosshair", "", "corsshair"));
		assertEquals(SearchMatch.TYPO, rank("Waypoints", "", "waypionts"));
		// A slip inside a word still being typed.
		assertEquals(SearchMatch.TYPO, rank("Crosshair", "", "crpss"));
		// A setting's word, one letter off.
		assertEquals(SearchMatch.TYPO, rank("Zoom", "Scroll sensitivity", "sensitivty"));
	}

	@Test
	void doesNotGuessShortWordsOrFarOnes() {
		assertEquals(SearchMatch.NONE, rank("FPS", "Frames", "fsp"));
		assertEquals(SearchMatch.NONE, rank("Keystrokes", "Shows WASD", "zebra"));
		assertEquals(SearchMatch.NONE, rank("Crosshair", "", "crowbar"));
	}

	@Test
	void everyWordMustBeFound() {
		assertEquals(SearchMatch.NAME_WORD, rank("Armor Status", "", "armor status"));
		assertEquals(SearchMatch.NONE, rank("Armor Status", "", "armor zebra"));
		assertEquals(SearchMatch.ELSEWHERE, rank("Armor Status", "durability", "armor durability"));
	}

	@Test
	void blankMatchesEverything() {
		assertEquals(0, SearchMatch.query("   ").length);
		assertEquals(SearchMatch.WHOLE_NAME, rank("Zoom", "", ""));
	}

	@Test
	void distanceCountsSwapsAsOne() {
		assertEquals(1, SearchMatch.distance("ab", "ba", 2));
		assertEquals(1, SearchMatch.distance("zoom", "zom", 2));
		assertEquals(3, SearchMatch.distance("abcdef", "uvwxyz", 2));
		assertTrue(SearchMatch.near("waypionts", "waypoints", 2));
		assertFalse(SearchMatch.near("abcd", "wxyz", 1));
		assertEquals(0, SearchMatch.allowedSlips(3));
		assertEquals(1, SearchMatch.allowedSlips(7));
		assertEquals(2, SearchMatch.allowedSlips(8));
	}
}

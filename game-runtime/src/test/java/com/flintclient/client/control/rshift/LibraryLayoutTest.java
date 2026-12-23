package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

/**
 * The 1.0.9 Library's paging and layout rules: results per page (CurseForge at most 50), the page count the app can reach,
 * the pager's buttons with their gaps, "1–20 of 12,480", how many pack cards share a row at every content width the
 * supported windows give, project links, and what the Library remembers.
 */
class LibraryLayoutTest {
	@Test
	void resultsPerPageFollowTheSource() {
		assertEquals(100, LibraryPage.effectivePerPage(100, false));
		assertEquals(50, LibraryPage.effectivePerPage(100, true), "CurseForge shows at most 50");
		assertEquals(20, LibraryPage.effectivePerPage(20, true));
		assertEquals(20, LibraryPage.effectivePerPage(0, false), "nothing remembered: 20");
		assertArrayEquals(new String[] {"10 per page", "20 per page", "50 per page", "100 per page"}, LibraryPage.perPageNames(false));
		assertArrayEquals(new String[] {"10 per page", "20 per page", "50 per page"}, LibraryPage.perPageNames(true));
	}

	@Test
	void pagesStopWhereTheAppStops() {
		assertEquals(1, LibraryPage.pages(0, 20));
		assertEquals(1, LibraryPage.pages(20, 20));
		assertEquals(2, LibraryPage.pages(21, 20));
		assertEquals(224, LibraryPage.pages(4_480, 20));
		// The app pages to offset 9000 at most: the last page starts there.
		assertEquals(LibraryPage.MAX_OFFSET / 20 + 1, LibraryPage.pages(500_000, 20));
		assertEquals(LibraryPage.MAX_OFFSET / 100 + 1, LibraryPage.pages(500_000, 100));
	}

	@Test
	void pagerShowsAtMostSevenSlots() {
		assertArrayEquals(new int[] {0, 1, 2}, LibraryPage.pageButtons(1, 3));
		assertArrayEquals(new int[] {0, 1, 2, 3, 4, -1, 623}, LibraryPage.pageButtons(0, 624));
		assertArrayEquals(new int[] {0, -1, 49, 50, 51, -1, 623}, LibraryPage.pageButtons(50, 624));
		assertArrayEquals(new int[] {0, -1, 619, 620, 621, 622, 623}, LibraryPage.pageButtons(623, 624));
		for (int pages = 1; pages < 40; pages++) {
			for (int page = 0; page < pages; page++) {
				int[] b = LibraryPage.pageButtons(page, pages);
				assertTrue(b.length <= 7);
				boolean current = false;
				for (int v : b) {
					current |= v == page;
				}
				assertTrue(current, "the current page is always a button (" + page + " of " + pages + ")");
			}
		}
	}

	@Test
	void rangeReadsLikeTheDesign() {
		assertEquals("1–20 of 12,480", LibraryPage.range(0, 20, 20, 12_480));
		assertEquals("41–47 of 47", LibraryPage.range(2, 20, 7, 47));
		assertEquals("", LibraryPage.range(0, 20, 0, 0));
	}

	@Test
	void onePageSaysHowManyInWords() {
		assertEquals("1 result", LibraryPage.resultCount(1));
		assertEquals("20 results", LibraryPage.resultCount(20));
		assertEquals("1,250 results", LibraryPage.resultCount(1250));
	}

	@Test
	void packRowsShowA16By9Picture() {
		// 128×72 px at 1080p (units are half a pixel there), in a 96 px row: every row the same height, no partial cards.
		assertEquals(16F / 9F, LibraryPage.THUMB_W / LibraryPage.THUMB_H, 0.001F);
		assertTrue(LibraryPage.THUMB_H < LibraryPage.PACK_ROW_H);
	}

	@Test
	void projectLinks() {
		assertEquals("https://modrinth.com/mod/sodium", LibraryPage.projectUrl("modrinth", "mod", "sodium", "AANobbMI"));
		assertEquals("https://modrinth.com/shader/AbC", LibraryPage.projectUrl("modrinth", "shader", "", "AbC"));
		assertEquals("https://www.curseforge.com/minecraft/texture-packs/faithful-32x", LibraryPage.projectUrl("curseforge", "resourcepack", "faithful-32x", "1"));
		assertNull(LibraryPage.projectUrl("curseforge", "mod", "", "238222"), "no slug: no CurseForge page");
	}

	@Test
	void prefsKeepOnlyKnownValues() {
		LibraryPrefs prefs = LibraryPrefs.unsaved();
		JsonObject o = new JsonObject();
		o.addProperty("perPage", 37);
		o.addProperty("sort", "random");
		o.addProperty("source", "planetminecraft");
		prefs.read(o);
		assertEquals(20, prefs.perPage());
		assertEquals("", prefs.sort());
		assertEquals("modrinth", prefs.source());
		o.addProperty("perPage", 50);
		o.addProperty("sort", "updated");
		o.addProperty("source", "curseforge");
		prefs.read(o);
		assertEquals(50, prefs.toJson().get("perPage").getAsInt());
		assertEquals("updated", prefs.toJson().get("sort").getAsString());
		assertEquals("curseforge", prefs.toJson().get("source").getAsString());
	}
}

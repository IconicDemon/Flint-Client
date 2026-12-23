package com.flintclient.client.module.news;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class NoteGroupsTest {
	/** 1.0.8's points as the launcher bundles them (a flat list). */
	private static final List<String> NOTES_108 = List.of(
		"Random freezes on Windows are fixed: Java's memory clean-up no longer stalls the game, and Flint's own work stays off the drawing thread.",
		"Linux and macOS: fullscreen uses the system's own, F11 always gets you out again, and laptops with two graphics cards use the faster one.",
		"Minecraft 1.8.9 now starts on Linux.",
		"Host with friends: open your single-player world to friends over the internet, free, with no relay and no added lag.",
		"Other mods keep their own menus, keys and defaults: Flashback, Axiom, Essential and Dynamic FPS work as they do in any launcher.",
		"Faster first launch and smaller downloads.",
		"A cleaner look: a new font, calmer Music Player and map settings, real winter recordings and tidier settings.");

	@Test
	void sortsAFlatListIntoNewImprovedAndFixed() {
		NoteGroups.Grouped g = NoteGroups.group(NOTES_108);
		assertEquals(List.of(NOTES_108.get(3)), g.added());
		assertEquals(List.of(NOTES_108.get(1), NOTES_108.get(4), NOTES_108.get(5), NOTES_108.get(6)), g.improved());
		assertEquals(List.of(NOTES_108.get(0), NOTES_108.get(2)), g.fixed());
		assertEquals(NOTES_108.size(), g.size());
	}

	@Test
	void fixedWinsOverNew() {
		assertEquals(NoteGroups.Kind.FIXED, NoteGroups.kind("You can now open the map again: the crash on opening it is fixed."));
		assertEquals(NoteGroups.Kind.FIXED, NoteGroups.kind("Capes no longer look blurry."));
		assertEquals(NoteGroups.Kind.FIXED, NoteGroups.kind("Voice chat works again on 1.21.1."));
	}

	@Test
	void newOnlyAtTheStartOrForSomethingYouCanNowDo() {
		assertEquals(NoteGroups.Kind.NEW, NoteGroups.kind("New: the Raspberry theme."));
		assertEquals(NoteGroups.Kind.NEW, NoteGroups.kind("A new emote wheel."));
		assertEquals(NoteGroups.Kind.NEW, NoteGroups.kind("You can now send files in chat."));
		assertEquals(NoteGroups.Kind.IMPROVED, NoteGroups.kind("A cleaner look: a new font."));
		assertEquals(NoteGroups.Kind.IMPROVED, NoteGroups.kind("Faster first launch."));
	}

	@Test
	void emptyListGivesEmptyGroups() {
		NoteGroups.Grouped g = NoteGroups.group(List.of());
		assertEquals(0, g.size());
	}

	@Test
	void draftNotesComeFirstAndKeepTheirGroups() {
		WhatsNew.Note draft = WhatsNew.draft109();
		assertEquals("1.0.9", draft.version());
		assertEquals(draft.points().size(), draft.added().size() + draft.improved().size() + draft.fixed().size());
		assertEquals(4, draft.highlights().size());
	}
}

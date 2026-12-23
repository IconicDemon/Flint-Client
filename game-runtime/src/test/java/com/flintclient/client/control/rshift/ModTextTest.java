package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class ModTextTest {
	@Test
	void dropsSentencesThatPointAtAnotherClient() {
		assertEquals("A modern rendering engine that greatly improves performance.",
			ModText.description("A modern rendering engine that greatly improves performance. By Example Studio, best with Acme Client."));
		assertEquals("Shows your armor.", ModText.description("Shows your armor. Works best with Acme Client!"));
		assertEquals("Zoom in.", ModText.description("Made for Acme Launcher. Zoom in."));
		assertEquals("Fast.", ModText.description("Fast. BEST WITH Acme Client"));
		// One word, as such names often are.
		assertEquals("Toggle sprint.", ModText.description("Toggle sprint. By Example Studio, best with AcmeClient."));
		assertEquals("Zoom.", ModText.description("Zoom. Made for the AcmeLauncher."));
	}

	@Test
	void keepsEverythingElse() {
		assertEquals("Sodium v1.2 is fast. It is free!", ModText.description("Sodium v1.2 is fast.  It is free!"));
		assertEquals("Best mod ever, honestly.", ModText.description("Best mod ever, honestly."), "\"best\" alone is fine");
		// The wording alone is an author's own: only a named client or launcher after it makes an advert.
		assertEquals("Tidy. Made for builders.", ModText.description("Tidy. Made for builders."));
		assertEquals("A 16x PvP pack made for bridging.", ModText.description("A 16x PvP pack made for bridging."));
		assertEquals("Looks best with shaders.", ModText.description("Looks best with shaders."));
		assertEquals("Works best with the default font.", ModText.description("Works best with the default font."));
	}

	@Test
	void anAdvertAloneLeavesNothing() {
		assertEquals("", ModText.description("By Example Studio, best with Acme Client."));
		assertEquals("", ModText.description(""));
		assertEquals("", ModText.description(null));
	}

	@Test
	void sentencesSplitOnlyAtRealEnds() {
		assertEquals(List.of("v1.2.3 adds 2.5x zoom.", "Done"), ModText.sentences("v1.2.3 adds 2.5x zoom. Done"));
	}

	@Test
	void versionReadsLikeAPerson() {
		assertEquals("Version 0.9.4", ModText.version("mc26.4-0.9.4-fabric", "26.4"));
		assertEquals("Version 0.6.2", ModText.version("1.21.1-0.6.2", "1.21.1"));
		assertEquals("Version 0.6.2", ModText.version("0.6.2+1.21.1", "1.21.1"));
		assertEquals("Version 2.3.1", ModText.version("v2.3.1", ""));
		assertEquals("Version 1.0.0", ModText.version("fabric-1.0.0-beta.3", ""));
		assertEquals("", ModText.version("", "26.4"));
		assertEquals("", ModText.version("26.4", "26.4"), "only the game's version: nothing to show");
	}

	@Test
	void remoteTextIsMadeFitForTheUiFace() {
		// The face here draws Basic Latin only, like a subset font.
		java.util.function.IntPredicate latin = cp -> cp >= 0x20 && cp <= 0x7E;
		// Mathematical monospace letters (an author's "styled" summary) become plain letters, not a pixel-font line.
		assertEquals("The Default Dark Mode", ModText.display("\uD835\uDE83\uD835\uDE91\uD835\uDE8E Default Dark Mode", latin));
		// Full-width forms and ligatures fold; emoji are dropped; spaces tidied.
		assertEquals("ABC fi", ModText.display("\uFF21\uFF22\uFF23 \uFB01", latin));
		assertEquals("Fast mod", ModText.display("Fast \uD83D\uDE80 mod", latin));
		assertEquals("", ModText.display("\u4E2D\u6587", latin), "nothing drawable: empty, the caller picks its own words");
		// Letters the face can't draw are never dropped one by one (the text would come out in fragments): empty instead.
		assertEquals("", ModText.display("\u0411\u044B\u0441\u0442\u0440\u044B\u0439 \u043C\u043E\u0434 1.2", latin));
		assertEquals("", ModText.display("Adds \u9F99 to Minecraft", latin));
		assertEquals("", ModText.display(null, latin));
	}

	@Test
	void aRefusalIsNotACheckThatFailed() {
		org.junit.jupiter.api.Assertions.assertTrue(LibraryDetail.refusal("Acme Mod isn't available for Minecraft 26.4."));
		org.junit.jupiter.api.Assertions.assertTrue(LibraryDetail.refusal("Example Lib: incompatible with Acme Mod"));
		org.junit.jupiter.api.Assertions.assertFalse(LibraryDetail.refusal("unreachable"));
		org.junit.jupiter.api.Assertions.assertFalse(LibraryDetail.refusal("Couldn't load a project from CurseForge"));
		org.junit.jupiter.api.Assertions.assertFalse(LibraryDetail.refusal("Modrinth is rate limiting Flint; try again in a minute."));
	}
}

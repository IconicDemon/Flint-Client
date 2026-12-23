package com.flintclient.client.control.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The menu's theme: the app's seven looks and its fonts, read back from what was saved. */
class MenuThemeTest {
	@Test
	void missingPartsAreFlintsOwn() {
		assertEquals(MenuTheme.FLINT, new MenuTheme(null, null));
		assertEquals(MenuTheme.FLINT, MenuTheme.read(null, null));
		assertEquals(MenuTheme.FLINT, MenuTheme.read("plaid", "comic"));
	}

	@Test
	void savedPartsReadBack() {
		for (MenuTheme.Look look : MenuTheme.Look.values()) {
			for (MenuTheme.Font font : MenuTheme.Font.values()) {
				assertEquals(new MenuTheme(look, font), MenuTheme.read(look.id(), font.id()));
			}
		}
	}

	@Test
	void flintIsDawnsSlateWhiteAndOrange() {
		assertEquals(MenuTheme.Look.FLINT, MenuTheme.FLINT.look());
		assertEquals(0x0D0F12, MenuTheme.Look.FLINT.background);
		assertEquals(0xEDEDED, MenuTheme.Look.FLINT.ink);
		assertEquals(0xF97316, MenuTheme.FLINT.accentRgb());
		assertEquals(7, MenuTheme.Look.values().length, "Orange (Flint's own), Ice Cream, Mint, Cherry, Raspberry, Passion Fruit and Blueberry");
		assertEquals(java.util.List.of("Orange", "Ice Cream", "Mint", "Cherry", "Raspberry", "Passion Fruit", "Blueberry"),
			java.util.Arrays.stream(MenuTheme.Look.values()).map(MenuTheme.Look::label).toList(), "the names shown, no \"Flint \" prefix");
		assertEquals(java.util.List.of("flint", "icecream", "moss", "bloodstone", "raspberry", "dusk", "aurora"),
			java.util.Arrays.stream(MenuTheme.Look.values()).map(MenuTheme.Look::id).toList(), "the saved ids are kept");
		assertEquals("Orange", MenuTheme.Look.FLINT.label());
		assertEquals("flint", MenuTheme.Look.FLINT.id(), "the id saved settings use is kept");
	}

	@Test
	void raspberryIsTheNewPinkTheme() {
		MenuTheme.Look raspberry = MenuTheme.Look.RASPBERRY;
		assertEquals("raspberry", raspberry.id(), "saved, and named to the app, as raspberry");
		assertEquals("raspberry", raspberry.launcherId());
		assertEquals(raspberry, MenuTheme.read("raspberry", "default").look());
		assertEquals("Raspberry pink on charcoal", raspberry.note());
		assertEquals(0xDC74A4, raspberry.accent, "the app's raspberry pink (tokens.css), colour for colour");
		assertEquals(0x100A0D, raspberry.background);
		assertTrue(!raspberry.light(), "a dark theme");
	}

	@Test
	void spaceGroteskReplacedSoraAsTheThirdFont() {
		assertEquals(java.util.List.of("default", "minecraft", "grotesk"),
			java.util.Arrays.stream(MenuTheme.Font.values()).map(MenuTheme.Font::id).toList(), "the app's font ids, as it saves them");
		assertEquals("Space Grotesk", MenuTheme.Font.GROTESK.label());
		assertEquals(MenuTheme.Font.GROTESK, MenuTheme.Font.forLauncher("grotesk"));
		assertEquals(MenuTheme.Font.GROTESK, MenuTheme.Font.forLauncher(" Grotesk "));
		assertEquals(MenuTheme.Font.DEFAULT, MenuTheme.read("flint", "sora").font(), "a saved Sora (1.0.8) reads as the default");
		assertEquals(MenuTheme.Font.DEFAULT, MenuTheme.read("flint", "gothic").font(), "and so does Gothic (1.0.5 to 1.0.7)");
		assertEquals(null, MenuTheme.Font.forLauncher("sora"), "an id this game doesn't know");
		assertEquals(null, MenuTheme.Font.forLauncher(null));
	}

	@Test
	void theRemovedEmberLookReadsAsFlintsOwn() {
		assertEquals(MenuTheme.Look.FLINT, MenuTheme.read("ember", "default").look());
	}

	@Test
	void obsidianWasRemadeAsIceCreamTheLightTheme() {
		assertEquals(MenuTheme.Look.ICE_CREAM, MenuTheme.read("obsidian", "default").look(), "a saved Obsidian keeps working");
		assertEquals("icecream", MenuTheme.Look.ICE_CREAM.id());
		assertEquals(MenuTheme.Look.ICE_CREAM, MenuTheme.read("icecream", null).look());
		assertTrue(MenuTheme.Look.ICE_CREAM.light());
		for (MenuTheme.Look look : MenuTheme.Look.values()) {
			assertEquals(look == MenuTheme.Look.ICE_CREAM, look.light(), look + " light");
		}
	}
}

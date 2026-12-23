package com.flintclient.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ScaledFontTest {
	@Test
	void sizesAreQuantisedToTwentiethsAndKeptInRange() {
		assertEquals(460, ScaledFont.quantise(4.6F));
		assertEquals(575, ScaledFont.quantise(4.6F * 1.25F));
		assertEquals(345, ScaledFont.quantise(4.6F * 0.75F));
		assertEquals(345, ScaledFont.quantise(3.46F), "rounded to the nearest 0.05");
		assertEquals(50, ScaledFont.quantise(0.01F));
		assertEquals(6400, ScaledFont.quantise(500));
	}

	@Test
	void namesAreValidIdentifierPathsPerScale() {
		String name = ScaledFont.name("inter-semibold", 575, 3);
		assertEquals("scaled_inter-semibold_575_3", name);
		assertTrue(name.matches("[a-z0-9_.-]+"), name);
	}

	@Test
	void theSameFileAndSizeIsOneFace() {
		ScaledFont a = ScaledFont.of(FlintFonts.STRONG, 5.75F);
		assertSame(a, ScaledFont.of(FlintFonts.STRONG, 5.751F));
		assertSame(a, ScaledFont.scaled(FlintFonts.STRONG, 1.25F));
		assertSame(a, ScaledFont.exact(FlintFonts.STRONG, 5.75F));
		assertEquals(5.75F, a.size(), 1e-6);
		// Same file as STRONG, so its coverage and cap height follow the role.
		assertEquals(FlintFonts.STRONG.capHeightPx(2) * 1.25F, a.capHeightPx(2), 1e-4);
		assertTrue(a.covers("Coordinates − 12"));
		assertFalse(a.covers("单人"));
	}

	/** 12-22, H2: past 64 faces a new size got the nearest old one, so text at a new window size was drawn at another's. */
	@Test
	void aNewSizeIsAlwaysItsOwnFaceHoweverManyExist() {
		for (int i = 0; i < 64 + 40; i++) {
			float size = 1 + i * 0.05F;
			ScaledFont face = ScaledFont.of(FlintFonts.LABEL, size);
			assertEquals(ScaledFont.quantise(size), Math.round(face.size() * 100), "face " + i + " is its own size");
		}
		assertTrue(ScaledFont.count() >= 64 + 40);
		ScaledFont big = ScaledFont.of(FlintFonts.LABEL, 40);
		assertEquals(40, big.size(), 1e-6, "never the nearest smaller face");
		assertNotSame(ScaledFont.of(FlintFonts.LABEL, 40.05F), big);
	}

	@Test
	void wholePixelsMakesTheEmTheWholePixelsItIsRasterisedAt() {
		for (int s = 1; s <= FlintFonts.MAX_SCALE; s++) {
			for (float size = 0.5F; size <= 40; size += 0.0137F) {
				float snapped = ScaledFont.wholePixels(size, s);
				float drawn = ScaledFont.quantise(size) / 100.0F;
				int px = Math.max(1, Math.round(drawn * s));
				assertEquals(px, snapped * s, 1e-3F, size + " at " + s);
				// The face it names is rasterised at the same pixels (FreeType's em is round(size x oversample)): the same glyphs.
				float face = ScaledFont.quantise(snapped) / 100.0F;
				assertEquals(px, Math.round(face * s), size + " at " + s + " -> " + face);
			}
		}
		assertEquals(3.5F, ScaledFont.wholePixels(3.5F, 0), 1e-6, "no scale: the size as it is");
		assertEquals(3.5F, ScaledFont.wholePixels(3.5F, Float.NaN), 1e-6);
		assertEquals(14 / 2.5F, ScaledFont.wholePixels(5.55F, 2.5F), 1e-6, "a half-step scale: 13.875 px drawn at 14");
	}

	@Test
	void atPixelsGivesTheSameGlyphsAsTheSizeItWasAskedFor() {
		for (int s = 1; s <= 6; s++) {
			for (float size = 3; size <= 30; size += 0.097F) {
				ScaledFont asked = ScaledFont.of(FlintFonts.UI_BOLD, size);
				ScaledFont shared = ScaledFont.atPixels(FlintFonts.UI_BOLD, size, s);
				assertEquals(Math.round(asked.size() * s), Math.round(shared.size() * s), size + " at " + s);
				assertEquals(asked.fontFile(), shared.fontFile());
			}
		}
		// Sizes that round to the same pixels share one face (and so one font set per scale).
		assertSame(ScaledFont.atPixels(FlintFonts.UI_BOLD, 7.4F, 2), ScaledFont.atPixels(FlintFonts.UI_BOLD, 7.6F, 2), "15 px each");
		assertNotSame(ScaledFont.atPixels(FlintFonts.UI_BOLD, 7.4F, 2), ScaledFont.atPixels(FlintFonts.UI_BOLD, 7.8F, 2), "15 and 16 px");
	}

	/** The window's sizes stay out of the sizes asked for as such (what a screen's readying prepares), until asked so too. */
	@Test
	void facesSizedFromTheWindowAreKeptApartUntilAskedForBySize() {
		int all = ScaledFont.count();
		int window = ScaledFont.windowCount();
		ScaledFont sized = ScaledFont.atPixels(FlintFonts.LABEL, 47.3F, 3);
		assertEquals(4735, Math.round(sized.size() * 100), "142 px at 3");
		assertEquals(all + 1, ScaledFont.count());
		assertEquals(window + 1, ScaledFont.windowCount());
		assertSame(sized, ScaledFont.atPixels(FlintFonts.LABEL, 47.35F, 3));
		assertSame(sized, ScaledFont.of(FlintFonts.LABEL, 47.35F), "one face, asked for both ways");
		assertEquals(all + 1, ScaledFont.count());
		assertEquals(window, ScaledFont.windowCount(), "now among the sizes asked for");
		assertSame(sized, ScaledFont.atPixels(FlintFonts.LABEL, 47.3F, 3));
		assertEquals(window, ScaledFont.windowCount());
	}
}

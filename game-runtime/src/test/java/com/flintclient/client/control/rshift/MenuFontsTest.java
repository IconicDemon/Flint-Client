package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.MenuSize;
import com.flintclient.client.render.FontFace;
import com.flintclient.client.render.ScaledFont;
import com.flintclient.client.render.UiFont;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The Right Shift menu's text faces over a session of window and Menu size changes (12-22, H2): each window size gets its own
 * text sizes (never another window's, as past the old 64-face cap), the glyphs are those of the size asked for, and the faces
 * and fonts made stay few however long the session resizes.
 */
class MenuFontsTest {
	/** The windows a player's session goes through (laptops to 4K, a 16:10 and an ultrawide), as the owner's check lists them. */
	private static final int[][] WINDOWS = {
		{854, 480}, {1280, 720}, {1366, 768}, {1600, 900}, {1920, 1080}, {2560, 1440}, {3840, 2160}, {1920, 1200}, {2560, 1080},
		{1920, 1080}, {1280, 720}, {3840, 2160}, {2560, 1440}, {1366, 768}, {854, 480},
	};

	@Test
	void everyWindowSizeGetsItsOwnTextSizesWithTheGlyphsItAskedFor() {
		for (int step = 0; step <= Math.round((MenuStyle.MAX_FACTOR - MenuStyle.MIN_FACTOR) * 100); step++) {
			float f = Math.round(MenuStyle.MIN_FACTOR * 100 + step) / 100.0F;
			int s = MenuStyle.scaleFor(f);
			float u = f / s;
			for (MenuStyle.Type type : MenuStyle.Type.values()) {
				ScaledFont face = type.faceAt(u, s);
				ScaledFont asked = ScaledFont.of(type.role(), type.sizeAt(u));
				int px = Math.round(face.size() * s);
				// The pixels FreeType rasterises the em at (round(size x oversample)): the same as the size asked for, so the same
				// glyphs, advances and widths; and within half a pixel of the design size at this window.
				assertEquals(Math.round(asked.size() * s), px, type + " at f=" + f);
				assertTrue(Math.abs(type.sizeAt(u) * s - px) <= 0.5F + 0.026F * s, type + " at f=" + f);
				assertEquals(face.fontFile(), asked.fontFile(), type + " in its own weight");
			}
		}
	}

	@Test
	void theWarmUpMakesTheFacesTheMenuThenDraws() {
		if (UiFont.minecraft()) {
			return;
		}
		for (int[] w : WINDOWS) {
			for (MenuSize size : MenuSize.values()) {
				float f = MenuStyle.factorFor(w[0], w[1], size.zoom());
				int s = MenuStyle.scaleFor(f);
				List<FontFace> warm = MenuStyle.facesAt(f);
				MenuStyle.Type[] types = MenuStyle.Type.values();
				assertEquals(types.length, warm.size());
				for (int i = 0; i < types.length; i++) {
					assertSame(types[i].faceAt(f / s, s), warm.get(i), types[i] + " at " + w[0] + "x" + w[1] + " " + size);
				}
			}
		}
	}

	/**
	 * Thirty window changes through every size the check lists, each at every Menu size (90 menu sizes in all), back and forth: the
	 * faces and fonts (a face at one pixel scale, a font set once drawn) the menu's 29 types need stay few, and a window size seen
	 * again needs nothing new.
	 */
	@Test
	void aLongSessionOfResizesMakesFewFaces() {
		Set<ScaledFont> faces = identitySet();
		Set<String> fonts = new HashSet<>();
		Set<String> oldFonts = new HashSet<>();
		Set<Float> factors = new HashSet<>();
		int menus = 0;
		int afterFirstRound = 0;
		for (int round = 0; round < 2; round++) {
			for (int[] w : WINDOWS) {
				for (MenuSize size : MenuSize.values()) {
					float f = MenuStyle.factorFor(w[0], w[1], size.zoom());
					factors.add(f);
					int s = MenuStyle.scaleFor(f);
					for (MenuStyle.Type type : MenuStyle.Type.values()) {
						ScaledFont face = type.faceAt(f / s, s);
						faces.add(face);
						fonts.add(face + "@" + s);
						// Before: each type at the size asked for, a font set per type and menu size.
						oldFonts.add(ScaledFont.of(type.role(), type.sizeAt(f / s)) + "@" + s);
					}
					menus++;
				}
			}
			if (round == 0) {
				afterFirstRound = fonts.size();
			}
		}
		assertEquals(90, menus);
		assertEquals(afterFirstRound, fonts.size(), "a window and Menu size seen before needs nothing new");
		// The 9 windows at 3 Menu sizes come to 13 menu sizes (small windows all sit at the least factor): 69 faces and 97 fonts,
		// where each type at each one made 176 and 208 (and the old 64-face cap gave the rest another size).
		assertTrue(factors.size() >= 12, "menu sizes " + factors.size());
		assertTrue(faces.size() <= 80, "faces " + faces.size());
		assertTrue(fonts.size() <= 110, "fonts " + fonts.size() + " (before " + oldFonts.size() + ")");
		assertTrue(fonts.size() * 2 <= oldFonts.size() + 20, "about half as many as before: " + fonts.size() + " vs " + oldFonts.size());
	}

	/**
	 * Dragging a window's edge from 854 x 480 to 3840 x 2160 one pixel at a time, at every Menu size (as Linux and macOS redraw a
	 * live resize): bounded by the whole pixel sizes the text can take, not by the window sizes passed.
	 */
	@Test
	void aLiveResizeAcrossEverySizeStaysBounded() {
		Set<String> fonts = new HashSet<>();
		Set<Float> factors = new HashSet<>();
		for (MenuSize size : MenuSize.values()) {
			for (int width = 854; width <= 3840; width++) {
				int height = Math.round(width * 9 / 16.0F);
				float f = MenuStyle.factorFor(width, height, size.zoom());
				factors.add(f);
				int s = MenuStyle.scaleFor(f);
				for (MenuStyle.Type type : MenuStyle.Type.values()) {
					fonts.add(type.faceAt(f / s, s) + "@" + s);
				}
			}
		}
		assertTrue(fonts.size() <= 200, "fonts " + fonts.size() + " over " + factors.size() + " menu sizes (" + factors.size()
			* MenuStyle.Type.values().length + " before)");
	}

	/** Every menu size there is, from the least factor to the most: everything the menu's text can ever need, in one bound. */
	@Test
	void everyMenuSizeThereIsTogetherIsBounded() {
		Set<String> fonts = new HashSet<>();
		Set<ScaledFont> faces = identitySet();
		for (int step = 0; step <= Math.round((MenuStyle.MAX_FACTOR - MenuStyle.MIN_FACTOR) * 100); step++) {
			float f = Math.round(MenuStyle.MIN_FACTOR * 100 + step) / 100.0F;
			int s = MenuStyle.scaleFor(f);
			for (MenuStyle.Type type : MenuStyle.Type.values()) {
				ScaledFont face = type.faceAt(f / s, s);
				faces.add(face);
				fonts.add(face + "@" + s);
			}
		}
		assertTrue(fonts.size() <= 420, "fonts " + fonts.size() + ", faces " + faces.size());
	}

	private static Set<ScaledFont> identitySet() {
		Map<ScaledFont, Boolean> map = new IdentityHashMap<>();
		return java.util.Collections.newSetFromMap(map);
	}
}

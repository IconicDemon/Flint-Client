package com.flintclient.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.platform.FontRef;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The one font setting every Flint screen draws in (Minecraft's font or Flint's own), and what it leaves alone. */
class UiFontTest {
	@AfterEach
	void backToFlints() {
		UiFont.set(false);
	}

	@Test
	void outsideAnyScopeTheSettingDecides() {
		UiFont.set(false);
		assertEquals(PixelFace.OFF, PixelFace.everywhere());
		assertSame(FlintFonts.LABEL, PixelFace.shown(FlintFonts.LABEL), "Flint's own face as itself");
		UiFont.set(true);
		assertEquals(PixelFace.BY_SIZE, PixelFace.everywhere());
		assertTrue(PixelFace.shown(FlintFonts.LABEL) instanceof PixelFace, "Minecraft's font in its place");
		assertEquals(FlintFonts.LABEL.size, PixelFace.shown(FlintFonts.LABEL).size(), 1e-4, "at the size it stands in for");
	}

	@Test
	void aScreensScopeFollowsTheSettingToo() {
		UiFont.set(true);
		int was = UiFont.begin(3);
		try {
			assertEquals(3, PixelFace.everywhere(), "the screen's own pixel scale");
		} finally {
			UiFont.end(was);
		}
		UiFont.set(false);
		was = UiFont.begin(3);
		try {
			assertEquals(PixelFace.OFF, PixelFace.everywhere(), "Flint's faces as themselves");
			assertSame(FlintFonts.SMALL, PixelFace.shown(FlintFonts.SMALL));
		} finally {
			UiFont.end(was);
		}
		assertEquals(PixelFace.OFF, PixelFace.everywhere(), "back to the setting");
	}

	@Test
	void minecraftsOwnFacesStayAsTheyAre() {
		FontFace hud = new FontFace() {
			@Override
			public FontRef forScale(int scale) {
				return FontRef.MINECRAFT;
			}

			@Override
			public float size() {
				return 8;
			}

			@Override
			public float capHeightPx(int scale) {
				return 7 * scale;
			}

			@Override
			public boolean covers(String text) {
				return true;
			}

			@Override
			public boolean minecraft() {
				return true;
			}
		};
		UiFont.set(true);
		assertSame(hud, PixelFace.shown(hud), "the HUD keeps Minecraft's font at its own scale");
		PixelFace fixed = PixelFace.fixed(2);
		UiFont.set(false);
		assertSame(fixed, PixelFace.shown(fixed), "a label drawn in Minecraft's font on purpose (a map's) stays");
	}

	@Test
	void aChangeIsCountedSoLayoutsAreMadeAgain() {
		UiFont.set(false);
		int before = UiFont.version();
		UiFont.set(false);
		assertEquals(before, UiFont.version(), "the same font: nothing to lay out");
		UiFont.set(true);
		assertNotEquals(before, UiFont.version());
	}

	@Test
	void gothicIsOneOfFlintsOwnFacesNotMinecrafts() {
		UiFont.setFamily(UiFont.Family.GOTHIC);
		assertTrue(UiFont.gothic(), "the gothic face is on");
		assertEquals(false, UiFont.minecraft(), "it is not Minecraft's font");
		// Outside any scope the gothic face follows the Flint road (OFF), not the pixel road, so FlintFonts/ScaledFont pick the gothic file.
		assertEquals(PixelFace.OFF, PixelFace.everywhere(), "Flint's faces as themselves (gothic chosen in FlintFonts)");
		assertSame(FlintFonts.LABEL, PixelFace.shown(FlintFonts.LABEL), "the face stays a Flint face, not a PixelFace");
	}

	@Test
	void eachFaceIsCountedSoLayoutsAreMadeAgain() {
		UiFont.setFamily(UiFont.Family.DEFAULT);
		int atDefault = UiFont.version();
		UiFont.setFamily(UiFont.Family.GOTHIC);
		assertNotEquals(atDefault, UiFont.version(), "default to gothic re-lays out");
		int atGothic = UiFont.version();
		UiFont.setFamily(UiFont.Family.MINECRAFT);
		assertNotEquals(atGothic, UiFont.version(), "gothic to Minecraft re-lays out");
	}
}

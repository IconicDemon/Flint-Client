package com.flintclient.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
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
	void theAppsFontIdsPickTheFace() {
		assertEquals(UiFont.Family.GROTESK, UiFont.forLauncher("grotesk"));
		assertEquals(UiFont.Family.GROTESK, UiFont.forLauncher(" GROTESK "));
		assertEquals(UiFont.Family.DEFAULT, UiFont.forLauncher("default"));
		assertEquals(UiFont.Family.DEFAULT, UiFont.forLauncher("minecraft"), "no pixel font in Flint's menus in 1.0.9");
		assertEquals(UiFont.Family.DEFAULT, UiFont.forLauncher("sora"), "retired in 1.0.9");
		assertEquals(UiFont.Family.DEFAULT, UiFont.forLauncher("gothic"), "retired in 1.0.8");
		assertEquals(UiFont.Family.DEFAULT, UiFont.forLauncher("comic"), "a newer app's font");
		assertEquals(UiFont.Family.DEFAULT, UiFont.forLauncher(null));
	}

	@Test
	void spaceGroteskStandsInWeightForWeight() {
		assertEquals("spacegrotesk-regular.ttf", UiFont.fileFor("poppins-regular.ttf", UiFont.Family.GROTESK));
		assertEquals("spacegrotesk-medium.ttf", UiFont.fileFor("poppins-medium.ttf", UiFont.Family.GROTESK));
		assertEquals("spacegrotesk-semibold.ttf", UiFont.fileFor("poppins-semibold.ttf", UiFont.Family.GROTESK));
		assertEquals("spacegrotesk-bold.ttf", UiFont.fileFor("poppins-bold.ttf", UiFont.Family.GROTESK));
		assertEquals("outfit-bold.ttf", UiFont.fileFor("outfit-bold.ttf", UiFont.Family.GROTESK), "the wordmark stays the brand's");
		assertEquals("poppins-medium.ttf", UiFont.fileFor("poppins-medium.ttf", UiFont.Family.DEFAULT));
		assertEquals("poppins-medium.ttf", UiFont.fileFor("poppins-medium.ttf", UiFont.Family.MINECRAFT));
		// Every role's face is bundled in both faces (the jar carries spacegrotesk-*.ttf beside poppins-*.ttf, 1.8.9's too).
		for (FlintFonts role : FlintFonts.values()) {
			String shown = UiFont.fileFor(role.file(), UiFont.Family.GROTESK);
			assertTrue(UiFontTest.class.getResource("/assets/flintclient/font/" + shown) != null, shown + " is bundled");
		}
	}

	@Test
	void theOldUisFontIsSoraInPlaceOfTheDefaultOnly() {
		// 1.9.1 New vs Old: ui.look.font = old makes Flint's default face Sora; the app's own pick stays on top.
		assertEquals(UiFont.Family.SORA, UiFont.withLook(UiFont.Family.DEFAULT, true), "Old: the default face is Sora");
		assertEquals(UiFont.Family.GROTESK, UiFont.withLook(UiFont.Family.GROTESK, true), "Old: the app's Space Grotesk stays");
		assertEquals(UiFont.Family.MINECRAFT, UiFont.withLook(UiFont.Family.MINECRAFT, true), "Old: Minecraft's font stays");
		assertEquals(UiFont.Family.DEFAULT, UiFont.withLook(UiFont.Family.DEFAULT, false), "New: unchanged");
		assertEquals(UiFont.Family.GROTESK, UiFont.withLook(UiFont.Family.GROTESK, false), "New: unchanged");
		// The app's Minecraft pick keeps its 1.0.9 meaning (Flint's default face in the menus), which under Old is Sora.
		assertEquals(UiFont.Family.SORA, UiFont.withLook(UiFont.forLauncher("minecraft"), true));
		assertEquals(UiFont.Family.DEFAULT, UiFont.withLook(UiFont.forLauncher("minecraft"), false));
		assertEquals("sora-regular.ttf", UiFont.fileFor("poppins-regular.ttf", UiFont.Family.SORA));
		assertEquals("sora-medium.ttf", UiFont.fileFor("poppins-medium.ttf", UiFont.Family.SORA));
		assertEquals("sora-semibold.ttf", UiFont.fileFor("poppins-semibold.ttf", UiFont.Family.SORA));
		assertEquals("sora-bold.ttf", UiFont.fileFor("poppins-bold.ttf", UiFont.Family.SORA));
		assertEquals("outfit-bold.ttf", UiFont.fileFor("outfit-bold.ttf", UiFont.Family.SORA), "the wordmark stays the brand's");
		for (FlintFonts role : FlintFonts.values()) {
			String shown = UiFont.fileFor(role.file(), UiFont.Family.SORA);
			assertTrue(UiFontTest.class.getResource("/assets/flintclient/font/" + shown) != null, shown + " is bundled");
		}
		assertTrue(UiFontTest.class.getResource("/META-INF/licenses/OFL-Sora.txt") != null, "its licence ships with it");
	}

	@Test
	void soraIsAFaceOfItsOwnBesideSpaceGrotesk() {
		UiFont.setFamily(UiFont.Family.GROTESK);
		FontRef grotesk = FlintFonts.LABEL.forScale(2);
		ScaledFont body = ScaledFont.exact(FlintFonts.KIT_REGULAR, 7.5F);
		FontRef groteskBody = body.forScale(2);
		UiFont.setFamily(UiFont.Family.SORA);
		assertEquals(2, UiFont.faceKey(), "text laid out in another face is made again");
		assertNotSame(grotesk, FlintFonts.LABEL.forScale(2), "a role is its Sora font");
		assertEquals("sora-medium.ttf", FlintFonts.LABEL.fontFile(), "drawn from the bundled Sora");
		assertNotSame(groteskBody, body.forScale(2), "and so is a sized face kept in a field");
		UiFont.setFamily(UiFont.Family.GROTESK);
		assertSame(grotesk, FlintFonts.LABEL.forScale(2), "back to Space Grotesk: the same font as before");
		assertSame(groteskBody, body.forScale(2));
	}

	@Test
	void aChangeOfFaceIsANewFontAndANewLayout() {
		UiFont.setFamily(UiFont.Family.DEFAULT);
		int before = UiFont.version();
		FontRef poppins = FlintFonts.LABEL.forScale(2);
		ScaledFont body = ScaledFont.exact(FlintFonts.KIT_REGULAR, 7.5F);
		FontRef poppinsBody = body.forScale(2);
		assertEquals(0, UiFont.faceKey());
		UiFont.setFamily(UiFont.Family.GROTESK);
		assertNotEquals(before, UiFont.version(), "every Flint screen lays out again");
		assertEquals(1, UiFont.faceKey(), "text laid out in Poppins is made again");
		assertNotSame(poppins, FlintFonts.LABEL.forScale(2), "a role is its Space Grotesk font");
		assertNotSame(poppinsBody, body.forScale(2), "and so is a sized face kept in a field");
		assertSame(FlintFonts.LABEL.forScale(2), FlintFonts.LABEL.forScale(2), "made once");
		UiFont.setFamily(UiFont.Family.DEFAULT);
		assertSame(poppins, FlintFonts.LABEL.forScale(2), "back to Poppins: the same font as before");
		assertSame(poppinsBody, body.forScale(2));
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
	void eachFaceIsCountedSoLayoutsAreMadeAgain() {
		UiFont.setFamily(UiFont.Family.DEFAULT);
		int atDefault = UiFont.version();
		UiFont.setFamily(UiFont.Family.MINECRAFT);
		assertNotEquals(atDefault, UiFont.version(), "default to Minecraft re-lays out");
	}
}

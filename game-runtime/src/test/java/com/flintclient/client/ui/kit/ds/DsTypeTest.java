package com.flintclient.client.ui.kit.ds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.render.FlintFonts;
import com.flintclient.client.render.FontFace;
import com.flintclient.client.ui.kit.UiScale;
import org.junit.jupiter.api.Test;

/**
 * The 12-20 type ramp (lead ruling; owner: Flint's menu text read small and blurry beside 14.4 px body capitals at
 * 1080p). Sizes are in units; the kit draws at {@code halfStep(windowH / 540)}, at least 1.5.
 */
class DsTypeTest {
	/** Capitals in window pixels for {@code face} in a window {@code windowH} tall: Poppins' cap height times the em in pixels. */
	private static float capsPx(FontFace face, int windowH, FlintFonts file) {
		float scale = UiScale.flint(0, windowH * 16 / 9, windowH, 0, 0);
		return face.size() * scale * file.capHeight;
	}

	@Test
	void theRampIsTheLeadsRuling() {
		assertEquals(8.0F, DsType.CAPTION.size(), 1e-4F);
		assertEquals(10.0F, DsType.BODY.size(), 1e-4F);
		assertEquals(10.0F, DsType.LABEL.size(), 1e-4F);
		assertEquals(10.0F, DsType.STRONG.size(), 1e-4F);
		assertEquals(11.5F, DsType.TITLE.size(), 1e-4F);
		assertEquals(13.5F, DsType.HEADLINE.size(), 1e-4F);
		assertEquals(17.0F, DsType.DISPLAY.size(), 1e-4F);
		assertEquals(540, UiScale.FLINT_HEIGHT, "no global zoom: the kit still sizes by height / 540");
	}

	@Test
	void lineHeightsScaleWithTheRamp() {
		assertEquals(11.0F, DsType.lineHeight(DsType.CAPTION), 1e-4F);
		assertEquals(14.5F, DsType.lineHeight(DsType.BODY), 1e-4F);
		assertEquals(14.5F, DsType.lineHeight(DsType.LABEL), 1e-4F);
		assertEquals(14.5F, DsType.lineHeight(DsType.STRONG), 1e-4F);
		assertEquals(16.5F, DsType.lineHeight(DsType.TITLE), 1e-4F);
		assertEquals(18.0F, DsType.lineHeight(DsType.HEADLINE), 1e-4F);
		assertEquals(21.5F, DsType.lineHeight(DsType.DISPLAY), 1e-4F);
		for (FontFace face : DsType.ALL) {
			float ratio = DsType.lineHeight(face) / face.size();
			assertTrue(ratio >= 1.25F && ratio <= 1.5F, face + ": leading " + ratio);
		}
		// Another size: 1.4 x, on half units.
		assertEquals(9.0F, DsType.lineHeight(6.5F), 1e-4F);
	}

	@Test
	void bodyCapitalsReachTheTarget() {
		// 1080p: scale 2, a 20 px em; Poppins' capitals are 0.697 of it, 13.94 px, which the engines hint to 14 whole pixels.
		float at1080 = capsPx(DsType.BODY, 1080, FlintFonts.KIT_REGULAR);
		assertEquals(2.0F, UiScale.flint(0, 1920, 1080, 0, 0), 1e-4F);
		assertTrue(Math.round(at1080) >= 14, "body capitals at 1080p: " + at1080);
		assertTrue(at1080 >= 13.9F, "body capitals at 1080p: " + at1080);
		// 720p: scale 1.5 (the floor), a 15 px em, 10.46 px capitals.
		float at720 = capsPx(DsType.BODY, 720, FlintFonts.KIT_REGULAR);
		assertEquals(1.5F, UiScale.flint(0, 1280, 720, 0, 0), 1e-4F);
		assertEquals(10.5F, at720, 0.05F, "body capitals at 720p: " + at720);
		// 854 x 480 stays at the 1.5 floor: never smaller than 720p.
		assertEquals(at720, capsPx(DsType.BODY, 480, FlintFonts.KIT_REGULAR), 1e-4F);
		// Labels and the semibold weight are at least as big.
		assertTrue(capsPx(DsType.LABEL, 1080, FlintFonts.KIT_MEDIUM) >= at1080 - 0.05F);
		assertTrue(capsPx(DsType.STRONG, 1080, FlintFonts.KIT_SEMIBOLD) >= at1080 - 0.05F);
	}

	@Test
	void theRampKeepsItsOrder() {
		float last = 0;
		for (FontFace face : new FontFace[] {DsType.CAPTION, DsType.BODY, DsType.TITLE, DsType.HEADLINE, DsType.DISPLAY}) {
			assertTrue(face.size() > last, face + " is bigger than the step before");
			assertTrue(DsType.lineHeight(face) > (last == 0 ? 0 : DsType.lineHeight(last)));
			last = face.size();
		}
	}
}

package com.flintclient.client.control.hud.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.HudThemeId;
import com.flintclient.client.render.FontFace;
import com.flintclient.client.render.PixelFace;
import com.flintclient.client.render.UiFont;
import org.junit.jupiter.api.Test;

/**
 * The whole HUD follows Flint's one font setting: every style has its own face slot (so its own texts, "FPS" or "FPS:"), all in
 * the setting's face; with Minecraft's font chosen it is drawn at the HUD's own pixel scale, as the HUD always was.
 */
class HudFontTest {
	@Test
	void everyStyleHasItsOwnSlotInTheSettingsFace() {
		FontFace ui = HudFaces.face(HudFaces.ui(HudThemeId.FLINT));
		for (HudThemeId theme : HudThemeId.values()) {
			int index = HudFaces.ui(theme);
			assertTrue(index >= HudFaces.COUNT && index < HudFaces.TOTAL);
			assertEquals(theme, HudFaces.theme(index), "the style's own texts");
			assertSame(ui, HudFaces.face(index));
		}
		HudText label = new HudText("FPS", "FPS:", "fps");
		assertEquals("FPS:", label.line(HudText.HUD, HudFaces.ui(HudThemeId.CLASSIC)).text());
		assertEquals("fps", label.line(HudText.PREVIEW, HudFaces.ui(HudThemeId.MINIMAL)).text());
	}

	@Test
	void minecraftsFontIsTheHudsOwnPixelScale() {
		FontFace ui = HudFaces.face(HudFaces.ui(HudThemeId.CLASSIC));
		UiFont.Family was = UiFont.family();
		try {
			UiFont.setFamily(UiFont.Family.MINECRAFT);
			int scope = UiFont.begin();
			try {
				for (int scale = 1; scale <= 6; scale++) {
					assertEquals(scale, PixelFace.shown(ui).drawScale(scale), "pixel for pixel at scale " + scale);
				}
			} finally {
				UiFont.end(scope);
			}
		} finally {
			UiFont.setFamily(was);
		}
	}
}

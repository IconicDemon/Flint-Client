package com.flintclient.client.control.hud.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.HudThemeId;
import com.flintclient.client.control.model.mods.MusicMods.MusicPlayer;
import com.flintclient.client.render.FontFace;
import com.flintclient.client.render.PixelFace;
import com.flintclient.client.render.UiFont;
import org.junit.jupiter.api.Test;

/** Music Player's island themes: one colour set per theme, the open island's rows, and Spotify Island's spring settling. */
class MusicIslandTest {
	@Test
	void everyIslandThemeHasItsColours() {
		int islands = MusicPlayer.THEME.size() - 1;
		assertEquals(4, islands, "Dynamic Island, Liquid Glass, Tinted Glass, Graphite");
		assertEquals(islands, MusicPlayerView.ISLAND_COLORS.length);
		assertEquals(islands, MusicPlayerView.ISLAND_LIGHT.length);
		assertEquals(islands, MusicPlayerView.ISLAND_TEXT_SHADOW.length);
		for (int[] colors : MusicPlayerView.ISLAND_COLORS) {
			assertEquals(9, colors.length);
		}
		assertEquals(0xFF000000, MusicPlayerView.ISLAND_COLORS[0][0], "Dynamic Island is solid black");
		assertTrue(MusicPlayerView.ISLAND_COLORS[1][0] >>> 24 < 0x80, "Liquid Glass is see-through");
		assertTrue(MusicPlayerView.ISLAND_LIGHT[2][0] > 0, "Tinted Glass takes the cover's colour");
	}

	@Test
	void theOpenIslandFitsItsRows() {
		assertEquals(106, MusicPlayerView.openHeight(true, true), 0.001F, "Spotify Island's full height");
		assertEquals(85, MusicPlayerView.openHeight(true, false), 0.001F);
		assertEquals(93, MusicPlayerView.openHeight(false, true), 0.001F);
		assertEquals(68, MusicPlayerView.openHeight(false, false), 0.001F);
	}

	@Test
	void playerTextFollowsTheFontSettingAtMinecraftsCapHeight() {
		FontFace ui = HudFaces.face(HudFaces.UI);
		assertEquals(HudThemeId.FLINT, HudFaces.theme(HudFaces.UI));
		assertFalse(ui.minecraft(), "a Flint face, so the font setting decides how it is drawn");
		UiFont.Family was = UiFont.family();
		try {
			UiFont.setFamily(UiFont.Family.MINECRAFT);
			for (int scale = 1; scale <= 4; scale++) {
				FontFace shown = PixelFace.shown(ui);
				assertTrue(shown.minecraft());
				assertEquals(scale, shown.drawScale(scale), "Minecraft's font at the HUD's own scale, as before");
				assertEquals(7.0F * scale, shown.capHeightPx(scale), 0.01F);
			}
			UiFont.setFamily(UiFont.Family.DEFAULT);
			assertSame(ui, PixelFace.shown(ui), "Flint's own face");
			for (int scale = 1; scale <= 4; scale++) {
				assertEquals(7.0F * scale, ui.capHeightPx(scale), 0.05F * scale, "capitals as tall as Minecraft's (quantised to a twentieth)");
			}
		} finally {
			UiFont.setFamily(was);
		}
	}

	@Test
	void theSpringSettlesOnItsTarget() {
		float[] s = {MusicPlayerView.TINY_W, 0};
		for (int frame = 0; frame < 120; frame++) {
			MusicPlayerView.spring(s, MusicPlayerView.OPEN_W, 1 / 60.0F, false);
		}
		assertEquals(MusicPlayerView.OPEN_W, s[0], 0.01F);
		MusicPlayerView.spring(s, MusicPlayerView.TINY_W, 0.016F, true);
		assertEquals(MusicPlayerView.TINY_W, s[0], 0.0F, "snapped with Animation off");
	}
}

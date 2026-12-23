package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import org.junit.jupiter.api.Test;

class ModIconsTest {
	@Test
	void lightThemesTryTheLightPictureFirstThenTheBaseOne() {
		// Line icons (Crosshair, Hitbox) ship <id>_light.png: ink strokes that read on cream instead of an outlined white glyph.
		assertArrayEquals(new String[] { "hitbox_light", "hitbox" }, ModIcons.names("hitbox", true));
		assertArrayEquals(new String[] { "crosshairgroup_light", "crosshairgroup" }, ModIcons.names("crosshairgroup", true),
				"an icon with no light picture falls back to its own");
	}

	@Test
	void darkThemesOnlyUseTheBasePicture() {
		assertArrayEquals(new String[] { "hitbox" }, ModIcons.names("hitbox", false));
		assertArrayEquals(new String[] { "chat" }, ModIcons.names("chat", false), "never a _light picture on a dark theme");
	}

	@Test
	void aLightPictureSharesItsBaseIconsAccentMask() {
		// The accent pixels sit in the same place in <id>.png and <id>_light.png, so one <id>_accent.png serves both.
		assertEquals("hitbox_accent", ModIcons.maskName("hitbox"));
		assertEquals("hitbox_accent", ModIcons.maskName("hitbox_light"));
		assertEquals("chat_accent", ModIcons.maskName("chat"));
	}

	@Test
	void offDrawsNoTintSoTheBakedOffGreyShows() {
		assertEquals(0, ModIcons.tint(0));
		assertEquals(0, ModIcons.tint(0.005F), "a tile all but faded out counts as Off");
		assertNotEquals(0, ModIcons.tint(1));
		assertEquals(0xFF000000, ModIcons.tint(0.5F) & 0xFF000000, "an On tint is always opaque");
	}
}

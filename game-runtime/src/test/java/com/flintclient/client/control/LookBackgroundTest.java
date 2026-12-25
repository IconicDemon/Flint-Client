package com.flintclient.client.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.backdrop.LiveBackdrop;
import com.flintclient.client.control.model.MenuBackground;
import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The Old UI title background (1.9.1 "New vs Old"): 1.0.8's wallpapers in place of Flint Live, which is then never built. */
class LookBackgroundTest {
	@AfterEach
	void reset() {
		LookChoice.setForTest(Set.of());
	}

	@Test
	void theOldBackgroundIsTheWallpaperNotLive() {
		LookChoice.setForTest(EnumSet.of(LookChoice.Part.BACKGROUND));
		assertEquals(MenuBackground.CLASSIC, LiveBackdrop.pick(), "Old: Flint's screens draw the wallpaper where Classic draws the artwork");
		assertFalse(LiveBackdrop.on(), "Old: Flint Live is never built");
	}

	@Test
	void theOldBackgroundIsReadFromTheLaunchConfig() {
		assertTrue(LookChoice.parse("{\"ui\":{\"look\":{\"background\":\"old\",\"title\":\"old\"}}}").contains(LookChoice.Part.BACKGROUND));
		assertFalse(LookChoice.parse("{\"ui\":{\"look\":{\"background\":\"winter\"}}}").contains(LookChoice.Part.BACKGROUND), "winter is not old");
		assertFalse(LookChoice.parse("{\"ui\":{\"look\":{\"background\":\"new\"}}}").contains(LookChoice.Part.BACKGROUND));
	}
}

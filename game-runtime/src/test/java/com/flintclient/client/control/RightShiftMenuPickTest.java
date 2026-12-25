package com.flintclient.client.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.rshift.RightShiftMenu;
import com.flintclient.client.control.rshift.RightShiftMenu.Kind;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 1.9.1 "New vs Old": the one opener picks the 1.0.9 Flint menu or the 1.0.8 Right Shift menu from ui.look. */
class RightShiftMenuPickTest {
	@AfterEach
	void backToNew() {
		LookChoice.setForTest(EnumSet.noneOf(LookChoice.Part.class));
	}

	@Test
	void newUiAlwaysOpensTheFlintMenu() {
		for (boolean overGame : new boolean[] {false, true}) {
			for (boolean hudPage : new boolean[] {false, true}) {
				assertEquals(Kind.NEW_MENU, RightShiftMenu.pick(false, overGame, hudPage));
			}
		}
	}

	@Test
	void oldUiOpensTheHudPageOverAWorldAndTheWindowElsewhere() {
		// Right Shift over a world: the 1.0.8 HUD page (logo, EDIT FLINT MODS, HUDS, shortcuts).
		assertEquals(Kind.OLD_HUD_PAGE, RightShiftMenu.pick(true, true, true));
		// The HUD editor off this session: straight to the 1.0.8 window, as 1.0.8 did.
		assertEquals(Kind.OLD_WINDOW, RightShiftMenu.pick(true, true, false));
		// From the title screen, the pause menu or the HUD page's EDIT FLINT MODS: the 1.0.8 window.
		assertEquals(Kind.OLD_WINDOW, RightShiftMenu.pick(true, false, true));
		assertEquals(Kind.OLD_WINDOW, RightShiftMenu.pick(true, false, false));
	}

	@Test
	void followsTheLaunchConfigsRshiftPickOnly(@TempDir Path dir) throws Exception {
		Path config = dir.resolve("flint-performance.json");
		Files.writeString(config, "{\"ui\":{\"look\":{\"rshift\":\"old\",\"title\":\"new\"}}}", StandardCharsets.UTF_8);
		LookChoice.init(config);
		assertTrue(RightShiftMenu.old());

		Files.writeString(config, "{\"ui\":{\"look\":{\"rshift\":\"new\",\"title\":\"old\",\"pause\":\"old\"}}}", StandardCharsets.UTF_8);
		LookChoice.init(config);
		assertFalse(RightShiftMenu.old());

		// Missing or unreadable: the New UI.
		Files.writeString(config, "{\"ui\":{}}", StandardCharsets.UTF_8);
		LookChoice.init(config);
		assertFalse(RightShiftMenu.old());
		Files.writeString(config, "not json", StandardCharsets.UTF_8);
		LookChoice.init(config);
		assertFalse(RightShiftMenu.old());
	}
}

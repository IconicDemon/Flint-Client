package com.flintclient.client.control.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.control.model.MenuSize;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * General › Menu size and Menu transparency (owner 12-21: "both weren't working at all"): a change is read back at once (the
 * open menu reads the same object every frame) and survives a save and a fresh read (reopening, restarting).
 */
class MenuLookSettingsTest {
	@TempDir
	Path config;

	private ControlSettings settings() {
		return new ControlSettings(config, JsonStoreTest.CLOCK);
	}

	@Test
	void menuSizeAndTransparencyReadBackAtOnceAndAfterAFreshRead() {
		ControlSettings s = settings();
		s.load();
		assertEquals(MenuSize.MEDIUM, s.game(GameOptions.MENU_SIZE));
		assertTrue(s.setGame(GameOptions.MENU_SIZE, MenuSize.SMALL));
		assertTrue(s.setGame(GameOptions.MENU_TRANSPARENCY, 0));
		assertEquals(MenuSize.SMALL, s.game(GameOptions.MENU_SIZE), "live: the menu reads it the next frame");
		assertEquals(0, s.gameInt(GameOptions.MENU_TRANSPARENCY));
		assertTrue(s.save());

		ControlSettings again = settings();
		again.load();
		assertEquals(MenuSize.SMALL, again.game(GameOptions.MENU_SIZE), "kept after reopening");
		assertEquals(0, again.gameInt(GameOptions.MENU_TRANSPARENCY));

		assertTrue(again.setGame(GameOptions.MENU_SIZE, MenuSize.LARGE));
		assertTrue(again.setGame(GameOptions.MENU_TRANSPARENCY, 50));
		assertTrue(again.save());
		ControlSettings third = settings();
		third.load();
		assertEquals(MenuSize.LARGE, third.game(GameOptions.MENU_SIZE));
		assertEquals(50, third.gameInt(GameOptions.MENU_TRANSPARENCY));
	}
}

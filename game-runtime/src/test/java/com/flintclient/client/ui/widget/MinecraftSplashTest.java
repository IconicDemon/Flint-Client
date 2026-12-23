package com.flintclient.client.ui.widget;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * One splash line across the menu switch: Flint's menu takes the line Minecraft's own title screen shows. And the line goes where
 * the game puts it against each logo, inside the window (fit audit 12-22).
 */
class MinecraftSplashTest {
	@Test
	void flintsMenuShowsTheLineMinecraftsTitleShows() {
		MinecraftSplash.adopt("Merry X-mas!");
		assertEquals("Merry X-mas!", MinecraftSplash.line());
	}

	@Test
	void formattingCodesAreLeftOutAndBlankLinesChangeNothing() {
		MinecraftSplash.adopt("\u00A7kFUNKY\u00A7r LOL");
		assertEquals("FUNKY LOL", MinecraftSplash.line());
		MinecraftSplash.adopt("  ");
		MinecraftSplash.adopt(null);
		assertEquals("FUNKY LOL", MinecraftSplash.line());
	}

	@Test
	void eachLogoHasTheGamesOwnSplashPlace() {
		// 1.20 and later: the centre plus 123 across, 69 down against a logo 256 wide at 30.
		assertEquals(251.0F, MinecraftSplash.anchorX(256));
		assertEquals(39.0F, MinecraftSplash.anchorY(256));
		// 1.8.9 to 1.19.2: the centre plus 90 across, 70 down against the older picture, 274 wide at 30.
		assertEquals(227.0F, MinecraftSplash.anchorX(274));
		assertEquals(40.0F, MinecraftSplash.anchorY(274));
	}

	@Test
	void aLineThatFitsStaysWhereTheGamePutsIt() {
		float[] at = MinecraftSplash.fit(1200.0F, 2.0F, 150.0F, 2.0F, 16.0F, 1904.0F, 96.0F);
		assertEquals(1200.0F, at[0]);
		assertEquals(2.0F, at[1]);
	}

	@Test
	void aLongLineMovesInAlongTheLogoThenShrinksToStayInTheWindow() {
		// A 1024-pixel window, the line's centre at 900 px: its right end would be past 1008 (1024 less 16).
		float t = 2.0F;
		float textW = 600.0F;
		float k = 1.0F;
		float[] at = MinecraftSplash.fit(900.0F, k, textW, t, 16.0F, 1008.0F, 96.0F);
		assertEquals(900.0F - 96.0F, at[0], 0.001F, "moved in by the most it may");
		assertTrue(at[1] < k, "then made smaller");
		assertTrue(at[0] + MinecraftSplash.reachRight(at[1], textW, t) <= 1008.0F + 0.01F, "inside the window");
		// Only a little over: moved in just enough, its size kept.
		float over = 950.0F + MinecraftSplash.reachRight(1.0F, 200.0F, t) - 1008.0F;
		assertTrue(over > 0.0F && over < 96.0F);
		float[] near = MinecraftSplash.fit(950.0F, 1.0F, 200.0F, t, 16.0F, 1008.0F, 96.0F);
		assertEquals(950.0F - over, near[0], 0.01F);
		assertEquals(1.0F, near[1], 1.0e-4F);
		// No room at all: not drawn.
		assertEquals(0.0F, MinecraftSplash.fit(2000.0F, 1.0F, 200.0F, t, 16.0F, 1008.0F, 96.0F)[1]);
	}
}

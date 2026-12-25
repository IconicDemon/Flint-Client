package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * The in-game Library window at every window size the owner checks (854×480 to 3840×2160, 21:9 and 32:9-ish ultrawides) and
 * every Flint UI scaling: the window stays on screen, the tabs keep their words, the search keeps room to type (beside the
 * tabs, or on a row of its own), at least one whole result shows (the rest scroll), and a result keeps room for its name
 * beside its buttons. Minecraft's GUI scale doesn't enter: Flint's windows size themselves from the window
 * ({@link MenuStyle#factorFor}), so GUI scale 1–4 and auto give the same layout. Sizes are laid out as
 * {@code WindowScreen} and {@link ClassicLibraryPage} do, in design pixels; text is measured as Minecraft's font draws it (about
 * 6 font pixels a character at {@link MenuStyle#pixelScaleFor} window pixels each).
 */
class ClassicLibraryFitTest {
	private static final int[][] SIZES = {{854, 480}, {1280, 720}, {1366, 768}, {1920, 1080}, {2560, 1080}, {2560, 1440}, {3440, 1440}, {3840, 2160}};
	private static final float[] SCALING = {0.5F, 0.75F, 1F, 1.25F, 1.5F};
	private static final String[] TABS = {"Mods", "Resource Packs", "Shaders", "Your mods"};

	@Test
	void theLibraryFitsEveryWindow() {
		for (int[] size : SIZES) {
			for (float scaling : SCALING) {
				check(size[0], size[1], scaling);
			}
		}
	}

	private static void check(int w, int h, float scaling) {
		String at = w + "x" + h + " at " + scaling;
		float f = MenuStyle.factorFor(w, h, scaling);
		float d = 1.8F * f;
		int pixel = MenuStyle.pixelScaleFor(f);
		// WindowScreen: the block within the window's edges and its back button, at most 1320 × 820 design pixels.
		float edge = 24;
		float side = 52;
		float winW = Math.min(w / d - 2 * edge - 2 * side, 1320);
		float winH = Math.max(Math.min(460, h / d - 2 * edge), Math.min(820, h / d - 2 * edge));
		assertTrue(winW * d <= w && winH * d <= h + 1, at + ": the window is inside the screen");
		float inner = winW - 2 * 28;
		// The tabs: their words always whole (narrowed, never cut).
		float[] text = new float[TABS.length];
		float[] pref = new float[TABS.length];
		for (int i = 0; i < TABS.length; i++) {
			text[i] = TABS[i].length() * 6 * pixel / d;
			pref[i] = text[i] + 36;
		}
		float[] widths = ClassicLibraryPage.tabWidths(pref, inner, 8);
		float used = -8;
		for (int i = 0; i < TABS.length; i++) {
			used += widths[i] + 8;
			assertTrue(widths[i] >= text[i] + 8, at + ": the tab " + TABS[i] + " keeps its words (" + widths[i] + " for " + text[i] + ")");
		}
		assertTrue(used <= inner + 0.5F, at + ": the tabs fit the row");
		// The search: beside the tabs when there are 240 design pixels, else a whole row of its own.
		float beside = Math.min(inner - used - 24, Math.min(460, inner * 0.42F));
		boolean ownRow = ClassicLibraryPage.searchOwnRow(beside, 240);
		float fieldW = ownRow ? inner : beside;
		assertTrue(fieldW >= 240, at + ": room to type a search (" + fieldW + ")");
		// The results: at least one whole card under the bar; more scroll.
		float top = 28 + 56 + 8 + 44 + (ownRow ? 44 + 10 : 0) + 18;
		float list = winH - top - 28 - 26;
		assertTrue(list >= 124, at + ": one whole result shows (" + list + " for 124)");
		// A card: its name keeps 260 design pixels beside the Install button at least.
		float cardW = inner;
		int shown = ClassicLibraryPage.buttonsShown(cardW, 18, 76, 260, 10, new float[] {130, 240, 260});
		assertTrue(shown >= 1, at);
		assertTrue(cardW - 2 * 18 - 76 - 18 - 130 >= 260, at + ": the name has room beside Install");
		// The header: the title, Restart now (while mod changes wait for a restart) and the source, side by side.
		float title = 40 + "LIBRARY".length() * 6 * pixel / d * 1.5F;
		float restart = Math.max(150, "Restart now".length() * 6 * pixel / d + 2 * 16 + 14 + 8);
		float source = Math.max(150, "CurseForge".length() * 6 * pixel / d + 56);
		assertTrue(title + 16 + restart + 10 + source <= inner, at + ": the header keeps Restart now beside the source (" + (title + 16 + restart + 10 + source) + " for " + inner + ")");
		// The pop-up after a mod change ("This mod will work after you restart Minecraft"): on the whole screen, Close and
		// Restart now side by side with their words whole, inside the card.
		float screenW = w / d;
		float popW = ClassicLibraryConfirm.cardWidth(screenW);
		assertTrue(popW <= screenW - 2 * 24 + 0.01F && popW > 0, at + ": the pop-up is inside the screen");
		float restartText = "Restart now".length() * 6 * pixel / d;
		float closeText = "Close".length() * 6 * pixel / d;
		float[] buttons = ClassicLibraryConfirm.buttonWidths(popW, restartText + 2 * 16 + 14 + 8, closeText + 2 * 16);
		assertTrue(2 * ClassicLibraryConfirm.PAD + buttons[0] + ClassicLibraryConfirm.BUTTON_GAP + buttons[1] <= popW + 0.5F, at + ": both buttons fit the pop-up");
		assertTrue(buttons[0] >= restartText + 14 + 8 + 8, at + ": Restart now keeps its words (" + buttons[0] + ")");
		assertTrue(buttons[1] >= closeText + 8, at + ": Close keeps its word");
		// Its words: the sentence has room for a few words a line beside the icon.
		assertTrue(popW - 2 * ClassicLibraryConfirm.PAD - ClassicLibraryConfirm.ICON - 18 >= 160, at + ": the sentence has room (" + popW + ")");
	}

	@Test
	void thePopUpButtonsNarrowTogetherOnlyWhenTheyMust() {
		float[] wide = ClassicLibraryConfirm.buttonWidths(600, 170, 90);
		assertEquals(170, wide[0], 0.01F, "as wanted");
		assertEquals(ClassicLibraryConfirm.CANCEL_MIN, wide[1], 0.01F, "at least the least width");
		float[] narrow = ClassicLibraryConfirm.buttonWidths(300, 200, 150);
		assertEquals(300 - 2 * ClassicLibraryConfirm.PAD - ClassicLibraryConfirm.BUTTON_GAP, narrow[0] + narrow[1], 0.01F, "narrowed to the card exactly");
		assertEquals(200 / 150F, narrow[0] / narrow[1], 0.01F, "by the same share");
		assertEquals(ClassicLibraryConfirm.W, ClassicLibraryConfirm.cardWidth(4000), 0.01F, "at most 600 wide");
	}

	@Test
	void narrowWindowsGiveTheSearchItsOwnRowAndDropExtraButtons() {
		assertTrue(ClassicLibraryPage.searchOwnRow(200, 240));
		assertTrue(!ClassicLibraryPage.searchOwnRow(300, 240));
		float[] widths = ClassicLibraryPage.tabWidths(new float[] {100, 200, 100, 100}, 400, 8);
		float total = -8;
		for (float x : widths) {
			total += x + 8;
		}
		assertEquals(400, total, 0.01F, "narrowed to the row exactly");
		assertEquals(1, ClassicLibraryPage.buttonsShown(600, 18, 76, 260, 10, new float[] {130, 240, 260}), "Install alone on a narrow card");
		assertEquals(3, ClassicLibraryPage.buttonsShown(1300, 18, 76, 260, 10, new float[] {130, 240, 260}), "all three on a wide one");
	}
}

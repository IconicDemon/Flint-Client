package com.flintclient.client.ui.kit.ds;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.render.FontFace;
import com.flintclient.client.render.FontMetrics;
import com.flintclient.client.ui.kit.UiScale;
import org.junit.jupiter.api.Test;

/**
 * Every Ds component's box against the 12-20 type ramp: its text, line by line, fits inside it with room for direction A's
 * padding, at the two smallest windows Flint supports (854 x 480 and 1280 x 720, both drawn at the 1.5 floor) and at 1080p.
 * Widths that are fixed are checked against real text, measured by Poppins' own advances ({@link FontMetrics}).
 */
class DsLayoutTest {
	/** The windows checked, by height (width 16:9): 480, 720 and 1080. */
	private static final int[] WINDOWS = {480, 720, 1080};

	/** One box: its name, height in units, and the faces of the lines stacked in it. */
	private record Box(String name, float height, FontFace... lines) {
		float text() {
			float total = 0;
			for (FontFace face : lines) {
				total += DsType.lineHeight(face);
			}
			return total;
		}
	}

	private static Box[] boxes() {
		return new Box[] {
			new Box("DsButton SM", DsButton.Size.SM.height, DsType.LABEL),
			new Box("DsButton MD", DsButton.Size.MD.height, DsType.STRONG),
			new Box("DsButton LG", DsButton.Size.LG.height, DsType.STRONG),
			new Box("DsListRow", Ds.ROW, DsType.LABEL),
			new Box("DsListRow with a description", Ds.ROW_DESC, DsType.LABEL, DsType.BODY),
			new Box("DsTextField", Ds.H_MD, DsType.BODY),
			new Box("DsSearch", Ds.H_MD, DsType.BODY),
			new Box("DsSearch's shortcut chip", DsChipFace.TAG_HEIGHT, DsType.CAPTION),
			new Box("DsDropdown", Ds.H_SM, DsType.LABEL),
			new Box("DsTabs nav", DsTabs.NAV_ITEM, DsType.LABEL),
			new Box("DsTabs nav with a caption", DsTabs.NAV_CAPTIONED, DsType.LABEL, DsType.CAPTION),
			new Box("DsTabs pill", Ds.H_MD, DsType.LABEL),
			new Box("DsTabs underline", Ds.H_LG, DsType.LABEL),
			new Box("DsTabs top bar", DsTopBar.HEIGHT, DsType.LABEL),
			new Box("DsSegmented", Ds.H_SM, DsType.LABEL),
			new Box("DsTopBar wordmark", DsTopBar.HEIGHT, DsType.TITLE),
			new Box("DsChip", DsChip.HEIGHT, DsType.LABEL),
			new Box("DsBadge", DsBadge.HEIGHT, DsType.CAPTION),
			new Box("DsStatus", DsBadge.HEIGHT, DsType.CAPTION),
			new Box("DsKeyCap", DsKeyCap.HEIGHT, DsType.CAPTION),
			new Box("DsKeybind", Ds.H_SM, DsType.LABEL),
			new Box("DsIconButton count", DsIconButton.COUNT_H, DsType.CAPTION),
			new Box("DsToasts toast", DsToasts.Toast.HEIGHT, DsType.LABEL),
			new Box("DsSheet title", Ds.H_MD, DsType.TITLE),
			new Box("DsSlider", Ds.H_SM, DsType.LABEL),
			new Box("DsColorPicker", Ds.H_SM, DsType.LABEL),
		};
	}

	private static float scale(int windowH) {
		return UiScale.flint(0, windowH * 16 / 9, windowH, 0, 0);
	}

	private static int px(float units, float scale) {
		return Math.round(units * scale);
	}

	@Test
	void everyComponentsTextFitsItsBox() {
		for (int windowH : WINDOWS) {
			float s = scale(windowH);
			for (Box box : boxes()) {
				// The lines' pitch is the room the text needs; the box's pixels (rounded as Canvas.px) must hold them.
				assertTrue(px(box.height(), s) >= px(box.text(), s),
					box.name() + " at " + windowH + "p: " + box.height() + " units for " + box.text() + " of text");
				for (FontFace face : box.lines()) {
					// The ink (an em: ascenders to descenders) stays inside the box too, with at least a pixel either side.
					assertTrue(px(box.height(), s) >= px(face.size(), s) + 2, box.name() + " at " + windowH + "p: the ink fits");
				}
			}
		}
	}

	@Test
	void controlsKeepDirectionAsPaddingRatio() {
		// Direction A: a 40 px control around a 22 px line (0.41 of the line each side). The grown controls keep about that.
		float line = DsType.lineHeight(DsType.LABEL);
		float[] old = {(16 - 11) / 2.0F / 11, (20 - 11) / 2.0F / 11, (24 - 11) / 2.0F / 11};
		float[] now = {(Ds.H_SM - line) / 2 / line, (Ds.H_MD - line) / 2 / line, (Ds.H_LG - line) / 2 / line};
		for (int i = 0; i < old.length; i++) {
			assertTrue(Math.abs(now[i] - old[i]) <= 0.06F, "control " + i + ": padding ratio " + now[i] + " (was " + old[i] + ")");
		}
		assertTrue(Ds.H_SM < Ds.H_MD && Ds.H_MD < Ds.H_LG && Ds.ROW < Ds.ROW_DESC);
	}

	/** {@code text}'s width in units in {@code file} at {@code size} units, by its design advances. */
	private static float width(String file, float size, String text) {
		FontMetrics metrics = FontMetrics.of(file);
		assertNotNull(metrics, file);
		float em = 0;
		for (int i = 0; i < text.length(); ) {
			int cp = text.codePointAt(i);
			float a = FontMetrics.advanceEm(metrics, cp);
			em += Float.isNaN(a) ? 0.6F : a;
			i += Character.charCount(cp);
		}
		return em * size;
	}

	private static final String MEDIUM = "poppins-medium.ttf";
	private static final String REGULAR = "poppins-regular.ttf";

	@Test
	void fixedWidthsHoldTheirText() {
		// The key bind: its prompt in body text, a long key name beside the keyboard glyph, S12 padding either side.
		assertFits("DsKeybind prompt", width(REGULAR, DsType.BODY.size(), "Press a key…"), DsKeybind.PREF_W - 2 * Ds.S12);
		assertFits("DsKeybind key", width(MEDIUM, DsType.LABEL.size(), "Right Shift"), DsKeybind.PREF_W - 2 * Ds.S12 - Ds.ICON_SM - Ds.S8);
		// The slider's value box.
		assertFits("DsSlider value", width(MEDIUM, DsType.LABEL.size(), "100%"), DsSlider.VALUE_W - Ds.S8);
		assertFits("DsSlider value", width(MEDIUM, DsType.LABEL.size(), "0.75"), DsSlider.VALUE_W - Ds.S8);
		// The colour picker: the swatch (the height less S12) and "#FFFFFF".
		float swatch = Ds.H_SM - Ds.S12;
		assertFits("DsColorPicker hex", width(MEDIUM, DsType.LABEL.size(), "#FFFFFF"), 84 - swatch - Ds.S20);
		// A tag holds its word with the chip's padding.
		assertFits("DsStatus word", width(MEDIUM, DsType.CAPTION.size(), "Online"), 80);
	}

	private static void assertFits(String what, float text, float room) {
		assertTrue(text <= room, what + ": " + text + " units of text in " + room);
	}

	@Test
	void theSmallestWindowStillShowsAUsableList() {
		// 854 x 480 at the 1.5 floor is 320 units tall: under the top bar and the page margins, at least five rows show (the rest
		// scroll), and a dialog's title, two body lines and its buttons fit with room to spare.
		float screenH = 480 / scale(480);
		float listH = screenH - DsTopBar.HEIGHT - 2 * Ds.PAGE_MARGIN;
		assertTrue(listH / Ds.ROW_DESC >= 5, "rows at 854 x 480: " + listH / Ds.ROW_DESC);
		float dialog = 2 * Ds.S24 + DsType.lineHeight(DsType.TITLE) + Ds.S8 + 2 * DsType.lineHeight(DsType.BODY) + Ds.S24 + Ds.H_MD;
		assertTrue(dialog < screenH - 2 * Ds.PAGE_MARGIN, "a dialog at 854 x 480: " + dialog);
		assertTrue(screenH * 16 / 9 >= Ds.CONTENT_W, "the content column fits 854 wide");
	}
}

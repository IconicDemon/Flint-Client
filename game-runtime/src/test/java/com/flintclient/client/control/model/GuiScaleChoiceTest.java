package com.flintclient.client.control.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class GuiScaleChoiceTest {
	@Test
	void theCatalogHasAutoAndWholeAndHalfSteps() {
		assertEquals(9, GuiScaleChoice.count());
		assertEquals(0, GuiScaleChoice.requested(0), "index 0 is Auto");
		assertEquals(1.5, GuiScaleChoice.requested(2));
		assertEquals(2.5, GuiScaleChoice.requested(4));
		assertEquals(3.5, GuiScaleChoice.requested(6));
		assertEquals(5, GuiScaleChoice.requested(8));
		// options() feeds OptionSetting: key/label pairs, twice the count.
		assertEquals(18, GuiScaleChoice.options().length);
		assertEquals("1.5", GuiScaleChoice.options()[4]);
	}

	@Test
	void wholeOptionsHaveNoHalfStepsForLinesThatCannotDrawAFraction() {
		// 1.8.9: Auto, 1, 2, 3, 4, 5 only — six key/label pairs, none of them a half step.
		String[] whole = GuiScaleChoice.wholeOptions();
		assertEquals(12, whole.length);
		for (String s : whole) {
			assertTrue(!s.contains(".5"), "no half step: " + s);
		}
		assertEquals("auto", whole[0]);
		assertEquals("3", whole[2 * GuiScaleChoice.WHOLE_DEFAULT_INDEX], "the default is 3");
	}

	@Test
	void aRequestThatFitsIsUsedAsIs() {
		// 1920×1080: fits up to 1920/320 = 6 wide, 1080/240 = 4.5 tall, so the limit is 4.5.
		assertEquals(1.5, GuiScaleChoice.applied(1.5, 1920, 1080));
		assertEquals(2.5, GuiScaleChoice.applied(2.5, 1920, 1080));
		assertEquals(3.5, GuiScaleChoice.applied(3.5, 1920, 1080));
		assertEquals(4, GuiScaleChoice.applied(4, 1920, 1080));
	}

	@Test
	void aRequestTooBigIsClampedToTheLargestStepThatFits() {
		// 1280×720: limit is min(4, 3) = 3, so 3.5 and 5 drop to the largest step that still keeps 320×240.
		assertEquals(3, GuiScaleChoice.applied(3.5, 1280, 720), "720/3.5 = 205 < 240, so 3.5 overflows; drops to 3");
		assertEquals(3, GuiScaleChoice.applied(5, 1280, 720));
		assertEquals(2.5, GuiScaleChoice.applied(2.5, 1280, 720), "2.5 still fits: 720/2.5 = 288 ≥ 240");
	}

	@Test
	void autoUsesTheLargestStepThatFits() {
		assertEquals(4, GuiScaleChoice.applied(0, 1920, 1080), "limit 4.5 → largest step 4");
		assertEquals(3, GuiScaleChoice.applied(0, 1280, 720), "limit 3 → 3");
		assertEquals(5, GuiScaleChoice.applied(0, 3840, 2160), "limit 6.75 → 5 (catalog max)");
	}

	@Test
	void neverBelowOneEvenOnATinyWindow() {
		assertEquals(1, GuiScaleChoice.applied(2.5, 320, 240));
		assertEquals(1, GuiScaleChoice.applied(0, 200, 200), "too small for 320×240 still gets 1");
	}

	@Test
	void appliedScalesAlwaysKeepTheMinimumLayout() {
		// Every window from tiny to huge: the applied scale never makes the GUI smaller than 320×240 (unless it had to use 1).
		for (int h = 240; h <= 2400; h += 11) {
			int w = h * 16 / 9;
			for (int idx = 0; idx < GuiScaleChoice.count(); idx++) {
				double s = GuiScaleChoice.appliedFor(idx, w, h);
				assertTrue(s >= 1, w + "x" + h);
				assertTrue(s == 1 || (w / s >= GuiScaleChoice.MIN_W - 1e-6 && h / s >= GuiScaleChoice.MIN_H - 1e-6),
					w + "x" + h + " idx " + idx + " → " + s);
			}
		}
	}

	@Test
	void wholeTellsHalfStepsApart() {
		assertTrue(GuiScaleChoice.whole(2));
		assertTrue(GuiScaleChoice.whole(4));
		assertTrue(!GuiScaleChoice.whole(2.5));
		assertTrue(!GuiScaleChoice.whole(1.5));
	}
}

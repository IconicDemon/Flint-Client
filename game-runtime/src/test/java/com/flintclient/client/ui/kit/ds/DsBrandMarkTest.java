package com.flintclient.client.ui.kit.ds;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The Flint logo is never a line icon (owner rule): DsIcon.FLINT always routes to the real mark. */
class DsBrandMarkTest {
	@Test
	void theFlintIconIsAlwaysTheRealMark() {
		assertTrue(DsIcons.isBrandMark(DsIcon.FLINT));
	}

	@Test
	void everyOtherIconStaysALineIcon() {
		for (DsIcon icon : DsIcon.values()) {
			if (icon != DsIcon.FLINT) {
				assertFalse(DsIcons.isBrandMark(icon), icon.name());
			}
		}
	}
}

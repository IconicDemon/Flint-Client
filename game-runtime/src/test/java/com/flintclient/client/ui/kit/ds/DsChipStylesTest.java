package com.flintclient.client.ui.kit.ds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * At most two chip styles in the whole UI (owner-eye #5): the kit has exactly two chip faces, every tag kind is one of them or
 * plain text, filter chips and key caps share the neutral face's size and corner family, and each face's words keep 4.5:1 on
 * its fill over every surface in every theme.
 */
class DsChipStylesTest {
	@AfterEach
	void backToOrange() {
		DsTheme.use("flint");
	}

	@Test
	void theKitHasTwoChipStyles() {
		assertEquals(2, DsChipFace.values().length, "a neutral chip and an accent-outline chip, nothing else");
		Set<DsChipFace> used = EnumSet.noneOf(DsChipFace.class);
		for (DsBadge.Kind kind : DsBadge.Kind.values()) {
			if (kind.face() != null) {
				used.add(kind.face());
			}
		}
		assertEquals(EnumSet.allOf(DsChipFace.class), used);
		assertEquals(DsChipFace.NEUTRAL, DsBadge.Kind.NEUTRAL.face());
		assertEquals(DsChipFace.ACCENT, DsBadge.Kind.ACCENT.face(), "\"New\" is the accent-outline chip");
		for (DsBadge.Kind plain : new DsBadge.Kind[] {DsBadge.Kind.SUCCESS, DsBadge.Kind.WARNING, DsBadge.Kind.DANGER, DsBadge.Kind.MERIT}) {
			assertNull(plain.face(), plain + " is plain text, not a third chip");
		}
	}

	@Test
	void chipsShareOneSizeAndCornerFamily() {
		// 36 px chips and 30 px tags at 1080p since the 12-20 type ramp (units are half a design pixel), 8 px corners, the control radius.
		assertEquals(18, DsChip.HEIGHT, 1e-4F);
		assertEquals(18, DsChipFace.HEIGHT, 1e-4F);
		assertEquals(15, DsBadge.HEIGHT, 1e-4F);
		assertEquals(Ds.rControl(), DsChipFace.radius(), 1e-4F);
		assertEquals(4, DsChipFace.radius(), 1e-4F);
		assertTrue(DsKeyCap.HEIGHT <= DsChipFace.HEIGHT);
	}

	@Test
	void chipWordsKeepFourAndAHalfToOneInEveryTheme() {
		List<String> failures = new ArrayList<>();
		for (String id : DsTheme.ids()) {
			DsTheme.use(id);
			for (DsChipFace face : DsChipFace.values()) {
				for (float hover : new float[] {0, 1}) {
					int[] behind = DsTheme.under(face.fill(hover), DsTheme.chipSurfaces());
					DsContrastTest.need(failures, id + ": " + face + " chip words at hover " + hover, face.ink(hover), 4.5, behind);
				}
				assertEquals(0xFF, face.ink(0) >>> 24, id + ": chip words are opaque");
			}
			// The plain-text kinds read on every surface too.
			for (DsBadge.Kind kind : DsBadge.Kind.values()) {
				if (kind.face() == null && kind != DsBadge.Kind.MERIT) {
					DsContrastTest.need(failures, id + ": " + kind + " words", DsTheme.over(DsTheme.SURFACE_1 | 0xFF000000, kind.ink()), 4.5,
						DsTheme.SURFACE_1 | 0xFF000000);
				}
			}
		}
		assertEquals(List.of(), failures);
	}
}

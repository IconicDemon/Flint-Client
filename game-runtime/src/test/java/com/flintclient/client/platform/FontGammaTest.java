package com.flintclient.client.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Dark ink's coverage curve: empty and full stay so, partial coverage only rises, smoothly. */
class FontGammaTest {
	@Test
	void coverageRisesOnlyInBetween() {
		assertEquals(0, FontGamma.raise(0));
		assertEquals(255, FontGamma.raise(255));
		// Half covered draws at about 71%; a faint edge pixel (10%) at 17%.
		assertEquals(182, FontGamma.raise(128), 1);
		assertEquals(44, FontGamma.raise(26), 1);
		int previous = -1;
		for (int c = 0; c < 256; c++) {
			int raised = FontGamma.raise(c);
			assertTrue(raised >= c, "never lighter: " + c);
			assertTrue(raised >= previous, "rises with coverage: " + c);
			assertTrue(raised - c <= 60, "no jump: " + c);
			previous = raised;
		}
	}

	@Test
	void darkFacesAreNamedApart() {
		assertTrue(FontGamma.darkName("kitmedium_2" + FontGamma.DARK));
		assertFalse(FontGamma.darkName("kitmedium_2"));
		assertFalse(FontGamma.darkFace(12345L), "no face is dark until one is registered");
		FontGamma.register("kitmedium_2" + FontGamma.DARK, new Object());
		assertFalse(FontGamma.darkFace(12345L), "a provider without a FreeType face registers nothing");
	}
}

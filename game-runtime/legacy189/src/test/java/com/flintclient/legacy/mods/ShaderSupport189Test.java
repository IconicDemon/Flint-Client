package com.flintclient.legacy.mods;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ShaderSupport189Test {
	@Test
	void modernContextRunsThePasses() {
		assertNull(ShaderSupport189.reason(true, "4.6.0 NVIDIA 560.94"));
	}

	@Test
	void macLegacyContextTurnsThemOffWithAReason() {
		String why = ShaderSupport189.reason(false, "2.1 Metal - 89.3");
		assertTrue(why.contains("OpenGL 3.2") && why.contains("2.1 Metal"), why);
		assertTrue(ShaderSupport189.reason(false, null).contains("?"));
	}
}

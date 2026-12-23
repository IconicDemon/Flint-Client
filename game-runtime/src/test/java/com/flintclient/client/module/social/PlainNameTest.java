package com.flintclient.client.module.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;

/** Store names in plain letters (audit F14): fancy Unicode drew as a row of tiny broken glyphs in the Font setting. */
class PlainNameTest {
	@Test
	void smallCapitalsReadAsWordsInTitleCase() {
		assertEquals("Moon Dragon Ringtail", SocialLink.plainName("\u1D0D\u1D0F\u1D0F\u0274 \u1D05\u0280\u1D00\u0262\u1D0F\u0274 \u0280\u026A\u0274\u0262\u1D1B\u1D00\u026A\u029F"));
	}

	@Test
	void compatibilityLettersBecomeTheirOwn() {
		// Maths bold "Cape" and full-width "Fox".
		assertEquals("Cape", SocialLink.plainName("\uD835\uDC02\uD835\uDC1A\uD835\uDC29\uD835\uDC1E"));
		assertEquals("Fox", SocialLink.plainName("\uFF26\uFF4F\uFF58"));
	}

	@Test
	void plainNamesAndOtherScriptsStayAsTheyAre() {
		String plain = "Eternal Blade (blue)";
		assertSame(plain, SocialLink.plainName(plain));
		assertEquals("Caf\u00E9 No\u00EBl", SocialLink.plainName("Caf\u00E9 No\u00EBl"));
		assertEquals("\u541B\u4E3B", SocialLink.plainName("\u541B\u4E3B"));
	}

	@Test
	void anItemsNameIsPlainWhereverItIsMade() {
		SocialLink.Item it = new SocialLink.Item("id", "\u1D04\u1D00\u1D18\u1D07", "cape", false, null, false, -1);
		assertEquals("Cape", it.name());
	}
}

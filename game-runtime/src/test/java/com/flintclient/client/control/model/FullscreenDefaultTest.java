package com.flintclient.client.control.model;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** F11 starts borderless only on 26.x; the older lines start as vanilla's exclusive fullscreen (owner, 12-23). */
class FullscreenDefaultTest {
	@Test
	void only_26_lines_start_borderless() {
		for (String v : new String[] {"26.4.1", "26.4", "26.3", "26.2", "26.1.2", "26.1.1", "26.1"}) {
			assertTrue(GameOptions.borderlessByDefault(v), v);
		}
		for (String v : new String[] {"1.21.11", "1.21.10", "1.21.1", "1.19.2", "1.19", "1.8.9"}) {
			assertFalse(GameOptions.borderlessByDefault(v), v);
		}
	}

	@Test
	void an_unknown_version_keeps_borderless() {
		assertTrue(GameOptions.borderlessByDefault((String) null));
	}
}

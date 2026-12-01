package com.flintclient.client.control.model;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.model.mods.UtilityMods.TabEditor;
import org.junit.jupiter.api.Test;

/** Tab's ping: a server that hides pings (Hypixel sends 0 or 1 ms for everyone) shows N/A, not a perfect green. */
class TabPingTest {
	@Test
	void zeroAndOneMillisecondAreUnknown() {
		assertFalse(TabEditor.pingKnown(-1));
		assertFalse(TabEditor.pingKnown(0));
		assertFalse(TabEditor.pingKnown(1));
		assertTrue(TabEditor.pingKnown(2));
		assertTrue(TabEditor.pingKnown(45));
		assertTrue(TabEditor.pingKnown(999));
	}
}

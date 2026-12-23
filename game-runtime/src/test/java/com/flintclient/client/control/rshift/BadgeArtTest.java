package com.flintclient.client.control.rshift;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.feature.FlintPlayers;
import org.junit.jupiter.api.Test;

/** The Flint badge is the real Flint mark in the theme's colours (owner: never a rough redraw of the logo); the rest are their art. */
class BadgeArtTest {
	@Test
	void theFlintBadgeIsTheRealMark() {
		assertTrue(BadgeArt.brandMark(FlintPlayers.Tag.DEFAULT));
	}

	@Test
	void everyOtherBadgeKeepsItsOwnArt() {
		for (FlintPlayers.Tag tag : FlintPlayers.Tag.values()) {
			if (tag != FlintPlayers.Tag.DEFAULT) {
				assertFalse(BadgeArt.brandMark(tag), tag.name());
			}
		}
	}

	@Test
	void onlyTheCreamCoreTakesTheInk() {
		assertTrue(BadgeArt.core(0xFFF4EFE6));
		assertFalse(BadgeArt.core(0xFFD97706));
		assertFalse(BadgeArt.core(0x40FFFFFF));
	}
}

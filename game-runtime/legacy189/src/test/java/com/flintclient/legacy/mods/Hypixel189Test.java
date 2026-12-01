package com.flintclient.legacy.mods;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The Hypixel helpers on 1.8.9: what they hide and what they act on, as on the newer lines. */
class Hypixel189Test {
	@Test
	void hypixelHidesOnlyWhatItsSettingsAsk() {
		assertTrue(Hypixel.hides("[MVP+] Steve joined the lobby!", true, false, true));
		assertFalse(Hypixel.hides("[MVP+] Steve joined the lobby!", false, false, true));
		assertTrue(Hypixel.hides("Alex: gg", false, true, true));
		assertTrue(Hypixel.hides("[VIP] Alex: Good Game!!", false, true, true));
		assertFalse(Hypixel.hides("Alex: gg wp everyone", false, true, true), "only a plain GG line");
		assertFalse(Hypixel.hides("Alex: gg", false, false, true));
		assertTrue(Hypixel.hides("Friend > Alex joined.", false, false, false));
		assertFalse(Hypixel.hides("Friend > Alex joined.", false, false, true));
	}

	@Test
	void hypixelSeesAGamesEndAndYourKills() {
		assertTrue(Hypixel.gameOver("                    Reward Summary"));
		assertTrue(Hypixel.gameOver("Winner: Red Team"));
		assertFalse(Hypixel.gameOver("Alex: who is the winner"));
		assertFalse(Hypixel.gameOver("[MVP+] Griefer: Winner: Griefer"), "a player typing it");
		assertTrue(Hypixel.hides("[12\u272b] [MVP+] Alex: gg", false, true, true), "rank and level tags");
		assertTrue(Hypixel.yourKill("Alex was killed by FlintQA.", "FlintQA"));
		assertTrue(Hypixel.yourKill("Alex fell into the void. FlintQA.", "FlintQA"));
		assertFalse(Hypixel.yourKill("FlintQA was killed by Alex.", "FlintQA"));
	}
}

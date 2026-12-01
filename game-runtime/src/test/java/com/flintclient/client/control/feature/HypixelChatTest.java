package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The Hypixel mod's automations: only on Hypixel, only for Hypixel's own request line, never as a command flood. */
class HypixelChatTest {
	@Test
	void onlyHypixelsOwnAddressesCount() {
		for (String hypixel : new String[] {"hypixel.net", "mc.hypixel.net", "MC.Hypixel.NET:25565", "hypixel.net.", " stuck.hypixel.net "}) {
			assertTrue(HypixelChat.isHypixel(hypixel), hypixel);
		}
		for (String other : new String[] {"hypixel.net.example.org", "nothypixel.net", "hypixel.network", "play.example.com/hypixel.net", "[::1]:25565", "", "hypixel"}) {
			assertFalse(HypixelChat.isHypixel(other), other);
		}
		assertFalse(HypixelChat.isHypixel(null));
	}

	@Test
	void aRequestIsHypixelsLineNotSomethingAPlayerTyped() {
		String request = "-----------------------------------------------------\nFriend request from [MVP+] Notch\n[ACCEPT] - [DENY] - [BLOCK]\n"
			+ "-----------------------------------------------------";
		assertEquals("Notch", HypixelChat.friendRequestSender(request));
		assertEquals("jeb_", HypixelChat.friendRequestSender("Friend request from jeb_"));
		// Typed in chat, the words follow the sender's name, so they never start the line.
		assertNull(HypixelChat.friendRequestSender("[VIP] Griefer: Friend request from Notch"));
		assertNull(HypixelChat.friendRequestSender("Party > [MVP] Griefer: Friend request from Notch"));
		assertNull(HypixelChat.friendRequestSender("Griefer: hi\nGriefer: Friend request from Notch"));
		assertNull(HypixelChat.friendRequestSender("Friend request from someone_with_a_far_too_long_name"));
	}

	@Test
	void acceptsAreSpacedOut() {
		HypixelChat chat = new HypixelChat();
		assertTrue(chat.mayAccept(10_000));
		assertFalse(chat.mayAccept(10_500), "a repeated line right after doesn't send again");
		assertFalse(chat.mayAccept(10_000 + HypixelChat.ACCEPT_GAP_MS - 1));
		assertTrue(chat.mayAccept(10_000 + HypixelChat.ACCEPT_GAP_MS));
		assertTrue(new HypixelChat().mayAccept(0), "the first request is accepted at once");
	}

	@Test
	void autoGgStartsOnlyOnHypixelsOwnSummaryLine() {
		assertTrue(HypixelChat.isGameOver("                          Winner: [MVP+] Notch"));
		assertTrue(HypixelChat.isGameOver("                    1st Killer - [MVP+] Notch - 12"));
		assertTrue(HypixelChat.isGameOver("                             Reward Summary"));
		assertTrue(HypixelChat.isGameOver("Winner: Red Team"));
		assertTrue(HypixelChat.isGameOver("\u25ac\u25ac\u25ac\u25ac\u25ac\u25ac\u25ac\u25ac\u25ac\u25ac\u25ac\u25ac\n                 Bed Wars\n            Winners: Red Team"));
		// A player typing the words: any channel, any tags.
		assertFalse(HypixelChat.isGameOver("Griefer: Winner: Griefer"));
		assertFalse(HypixelChat.isGameOver("[MVP+] Griefer: Winner: Griefer"));
		assertFalse(HypixelChat.isGameOver("[12\u272b] [MVP++] Griefer: 1st Killer - Griefer"));
		assertFalse(HypixelChat.isGameOver("[RED] [3\u272b] Griefer: WINNER!"));
		assertFalse(HypixelChat.isGameOver("[SHOUT] [RED] Griefer: Reward Summary"));
		assertFalse(HypixelChat.isGameOver("Party > [VIP] Griefer: Winner: me"));
		assertFalse(HypixelChat.isGameOver("Guild > [MVP] Griefer [Officer]: Winners: us"));
		assertFalse(HypixelChat.isGameOver("From [MVP+] Griefer: Winner: you"));
		assertFalse(HypixelChat.isGameOver("<Griefer> Winner: Griefer"));
		assertFalse(HypixelChat.isGameOver("Notch joined the lobby!"));
	}

	@Test
	void playerChatIsToldFromServerLines() {
		assertTrue(HypixelChat.isPlayerChat("Notch: hi"));
		assertTrue(HypixelChat.isPlayerChat("[12\u272b] [MVP+] Notch: hi"));
		assertTrue(HypixelChat.isPlayerChat("Friend > Notch joined."));
		assertTrue(HypixelChat.isPlayerChat("To [VIP] Notch: hi"));
		assertFalse(HypixelChat.isPlayerChat("                 Winner: Notch"), "centred: Hypixel's");
		assertFalse(HypixelChat.isPlayerChat("Notch was killed by Alex."));
		assertFalse(HypixelChat.isPlayerChat(""));
	}

	@Test
	void antiGgHidesGgAfterAnyNumberOfTags() {
		for (String gg : new String[] {"Alex: gg", "[VIP] Alex: Good Game!!", "[12\u272b] [MVP+] Alex: gg", "[RED] [3\u272b] [MVP++] Alex: GG!",
			"[SHOUT] [BLUE] Alex: ggs", "Alex: gg wp.", "[1\u272b][VIP] Alex: gg", "Alex [Officer]: gg"}) {
			assertTrue(HypixelChat.isGgLine(gg), gg);
		}
		for (String other : new String[] {"Alex: gg wp everyone", "Alex: ggez noob", "Alex: egg", "Winner: Alex", "Party > Alex: gg",
			"[MVP+] Alex: gg? really", "Alex was killed by Steve. gg"}) {
			assertFalse(HypixelChat.isGgLine(other), other);
		}
	}

	@Test
	void autoGgGoesToAllChat() {
		assertEquals("ac gg", HypixelChat.ggCommand("gg"));
		assertEquals("ac Good game!", HypixelChat.ggCommand("  Good game!  "));
		assertEquals("achat gg", HypixelChat.ggCommand("/achat gg"), "a command is kept as typed");
		assertNull(HypixelChat.ggCommand("   "));
	}

	@Test
	void aPendingGgIsDroppedOnAWorldChangeOrLeaving() {
		Object game = new Object();
		Object lobby = new Object();
		HypixelChat.PendingGg gg = new HypixelChat.PendingGg();
		assertTrue(gg.start(game, 3, 100_000));
		assertFalse(gg.start(game, 3, 100_001), "one at a time");
		assertFalse(gg.tick(game));
		assertFalse(gg.tick(game));
		assertTrue(gg.tick(game), "sent after the delay, in the game's world");
		assertFalse(gg.pending());

		HypixelChat.PendingGg moved = new HypixelChat.PendingGg();
		assertTrue(moved.start(game, 3, 0));
		assertFalse(moved.tick(lobby), "sent to a lobby: dropped");
		assertFalse(moved.pending());
		assertFalse(moved.tick(lobby));
		assertFalse(moved.tick(game), "not sent when back either");

		HypixelChat.PendingGg left = new HypixelChat.PendingGg();
		assertTrue(left.start(game, 2, 0));
		assertFalse(left.tick(null), "left the server: dropped");
		assertFalse(left.pending());
	}

	@Test
	void autoGgWaitsTenSecondsBetweenGames() {
		Object game = new Object();
		HypixelChat.PendingGg gg = new HypixelChat.PendingGg();
		assertTrue(gg.start(game, 1, 50_000));
		assertTrue(gg.tick(game));
		assertFalse(gg.start(game, 1, 50_000 + HypixelChat.PendingGg.GAP_MS), "a second summary line straight after");
		assertTrue(gg.start(game, 1, 50_001 + HypixelChat.PendingGg.GAP_MS));
		assertFalse(gg.start(null, 1, 0), "no world, nothing to send to");
	}

	@Test
	void oofMatchesYourWholeNameOnly() {
		assertTrue(HypixelChat.killedByYou("Alex was killed by Steve.", "Steve"));
		assertTrue(HypixelChat.killedByYou("Alex was slain by Steve", "Steve"));
		assertFalse(HypixelChat.killedByYou("Alex was killed by Steve123.", "Steve"), "a longer name starting with yours");
		assertFalse(HypixelChat.killedByYou("Alex was killed by Steve_X.", "Steve"));
		assertTrue(HypixelChat.killedByYou("Alex was killed by Steve123. Steve was killed by Steve", "Steve"));
		assertFalse(HypixelChat.killedByYou("anything", ""));
	}
}

package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flintclient.client.control.feature.HypixelAssist.Cleanup;
import com.flintclient.client.control.feature.HypixelAssist.Outcome;
import com.flintclient.client.control.model.BoolSetting;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.MoreMods.Hypixel;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The Hypixel helpers: today's chat by default, clean-up on Hypixel's own lines, automatic messages spaced out and never from a player's words. */
class HypixelAssistTest {
	private static final Object WORLD = new Object();

	private static ModuleState state(BoolSetting... on) {
		ModuleState s = new ModuleState(Hypixel.DESCRIPTOR);
		for (BoolSetting b : on) {
			s.set(b, true);
		}
		return s;
	}

	@Test
	void defaultsChangeNothing() {
		ModuleState s = state();
		HypixelAssist assist = new HypixelAssist();
		for (String line : new String[] {"+25 coins!", "+5 Karma!", "Guild > Notch joined.", "[VIP] Griefer: gl", "You left the party.",
			"From [MVP+] Notch: hi", "The game starts in 5 seconds!", "[WATCHDOG ANNOUNCEMENT]", "jeb_ joined the guild!"}) {
			Outcome out = assist.incoming(line, s, 1_000_000, WORLD, "me");
			assertFalse(out.hide, line);
			assertFalse(out.ding, line);
			assertTrue(out.commands.isEmpty(), line);
		}
		assertEquals(Cleanup.values().length, Hypixel.cleanupSwitches().length);
		for (BoolSetting b : Hypixel.cleanupSwitches()) {
			assertFalse(b.defaultValue(), b.id());
		}
		assertTrue(Hypixel.GUILD_MESSAGES.defaultValue());
	}

	@Test
	void cleanupHidesServerLinesNotPlayersSayingTheSame() {
		assertTrue(HypixelAssist.matches(Cleanup.REWARDS, "+25 coins!", "+25 coins!", false));
		assertTrue(HypixelAssist.matches(Cleanup.REWARDS, "+120 Bed Wars Experience", "+120 Bed Wars Experience", false));
		assertFalse(HypixelAssist.matches(Cleanup.REWARDS, "+5 Karma!", "+5 Karma!", false));
		assertTrue(HypixelAssist.matches(Cleanup.KARMA, "+5 Karma!", "+5 Karma!", false));
		assertTrue(HypixelAssist.matches(Cleanup.TIP_REPLIES, "You tipped 5 players in 5 different games!", "You tipped 5 players in 5 different games!",
			false));
		assertTrue(HypixelAssist.matches(Cleanup.SHOUTS, "[SHOUT] [RED] Notch: hi", "[SHOUT] [RED] Notch: hi", true), "a shout is a player line");
		assertFalse(HypixelAssist.matches(Cleanup.SHOUTS, "Notch: [SHOUT] hi", "Notch: [SHOUT] hi", true));
		assertTrue(HypixelAssist.matches(Cleanup.ADS, "[VIP] Seller: join discord.gg/abc", "[VIP] Seller: join discord.gg/abc", true));
		assertFalse(HypixelAssist.matches(Cleanup.ADS, "Party > [VIP] Friend: discord.gg/abc", "Party > [VIP] Friend: discord.gg/abc", true),
			"party chat is never an ad");
		assertTrue(HypixelAssist.matches(Cleanup.BEDWARS_ADS, "[VIP] A: need 2 for bw pm me", "[VIP] A: need 2 for bw pm me", true));
		assertFalse(HypixelAssist.matches(Cleanup.BEDWARS_ADS, "[VIP] A: bw is fun", "[VIP] A: bw is fun", true));
		// A player typing a server line is a player's line: kept.
		assertFalse(HypixelAssist.matches(Cleanup.KARMA, "Griefer: +5 Karma!", "Griefer: +5 Karma!", true));
		String motd = "-----------------------\n          Guild Name: Flint\n  Be nice\n-----------------------";
		assertTrue(HypixelAssist.matches(Cleanup.GUILD_MOTD, motd, HypixelAssist.lines(motd).get(0), false));

		ModuleState s = state(Hypixel.HIDE_REWARDS, Hypixel.HIDE_QUESTS);
		HypixelAssist assist = new HypixelAssist();
		assertTrue(assist.incoming("+25 coins!", s, 0, WORLD, "me").hide);
		assertTrue(assist.incoming("--------------\nDaily Quest: Win a game Completed!\nRewards: 5 coins\n--------------", s, 0, WORLD, "me").hide);
		assertFalse(assist.incoming("Notch: +25 coins!", s, 0, WORLD, "me").hide);
		s.set(Hypixel.HIDE_SHOUTS, true);
		assertTrue(assist.incoming("[SHOUT] [RED] Notch: hi", s, 0, WORLD, "me").hide);
		s.set(Hypixel.GUILD_MESSAGES, false);
		assertTrue(assist.incoming("Guild > Notch left.", s, 0, WORLD, "me").hide);
	}

	@Test
	void antiGlHidesOnlyAPlainGoodLuck() {
		assertTrue(HypixelAssist.isGlLine("[MVP+] Notch: glhf"));
		assertTrue(HypixelAssist.isGlLine("Notch: Good luck!"));
		assertFalse(HypixelAssist.isGlLine("Notch: gl with that build, it looks bad"));
		assertFalse(HypixelAssist.isGlLine("Party > Notch: gl"), "party chat stays");
		assertFalse(HypixelAssist.isGlLine("The game starts in 1 second! gl"));
	}

	@Test
	void autoGlOncePerGame() {
		ModuleState s = state(Hypixel.AUTO_GL);
		HypixelAssist assist = new HypixelAssist();
		assertTrue(assist.incoming("The game starts in 10 seconds!", s, 0, WORLD, "me").commands.isEmpty(), "too early");
		assertEquals(List.of("ac glhf"), assist.incoming("The game starts in 5 seconds!", s, 1_000, WORLD, "me").commands);
		assertTrue(assist.incoming("The game starts in 1 second!", s, 60_000, WORLD, "me").commands.isEmpty(), "once per game");
		assertEquals(List.of("ac glhf"), assist.incoming("The game starts in 3 seconds!", s, 120_000, new Object(), "me").commands);
		// A player typing the countdown starts nothing.
		assertTrue(assist.incoming("Griefer: The game starts in 1 second!", s, 500_000, new Object(), "me").commands.isEmpty());
	}

	@Test
	void welcomeBackAndAfkReplyAreSpacedPerPlayer() {
		ModuleState s = state(Hypixel.AUTO_WB, Hypixel.AFK_REPLY, Hypixel.PM_SOUND);
		HypixelAssist assist = new HypixelAssist();
		assertEquals(List.of("gc wb Notch"), assist.incoming("Guild > Notch joined.", s, 10_000, WORLD, "me").commands);
		assertTrue(assist.incoming("Guild > Notch joined.", s, 60_000, WORLD, "me").commands.isEmpty(), "once per player every 10 minutes");
		assertTrue(assist.incoming("Friend > jeb_ joined.", s, 61_000, WORLD, "me").commands.isEmpty() == false);
		assertTrue(assist.incoming("Guild > me joined.", s, 900_000, WORLD, "me").commands.isEmpty(), "never yourself");

		assist.moved(1, 2, 3, 0, 0, 0);
		Outcome early = assist.incoming("From [MVP+] Notch: you there?", s, 60_000 * 2, WORLD, "me");
		assertTrue(early.ding);
		assertTrue(early.commands.isEmpty(), "not away yet");
		Outcome away = assist.incoming("From [MVP+] Notch: you there?", s, 60_000 * 6, WORLD, "me");
		assertEquals(List.of("msg Notch I'm away right now, I'll answer later."), away.commands);
		assertTrue(assist.incoming("From [MVP+] Notch: hello?", s, 60_000 * 7, WORLD, "me").commands.isEmpty(), "once per player every 5 minutes");
		// Typed in public chat, "From X:" doesn't start the reply.
		assertTrue(assist.incoming("[VIP] Griefer: From Notch: hi", s, 60_000 * 20, WORLD, "me").commands.isEmpty());
	}

	@Test
	void chatSwapGuildAndWatchdog() {
		ModuleState s = state(Hypixel.CHAT_SWAP, Hypixel.GUILD_WELCOME, Hypixel.SHARE_LEVEL_UP, Hypixel.THANK_WATCHDOG);
		HypixelAssist assist = new HypixelAssist();
		assertEquals(List.of("chat a"), assist.incoming("-----\n[MVP+] Notch has disbanded the party!\n-----", s, 0, WORLD, "me").commands);
		assertTrue(assist.incoming("Griefer: You left the party.", s, 100_000, WORLD, "me").commands.isEmpty());
		assertEquals(List.of("gc Welcome to the guild, jeb_!"), assist.incoming("[VIP] jeb_ joined the guild!", s, 200_000, WORLD, "me").commands);
		assertEquals(List.of("gc I just reached Hypixel Level 42!"), assist.incoming("      You are now Hypixel Level 42!", s, 300_000, WORLD, "me")
			.commands);
		assertEquals(List.of("ac Thanks Watchdog!"), assist.incoming("[WATCHDOG ANNOUNCEMENT]\nWatchdog has banned 1,000 players", s, 400_000,
			WORLD, "me").commands);
		assertTrue(assist.incoming("[WATCHDOG ANNOUNCEMENT]", s, 500_000, WORLD, "me").commands.isEmpty(), "at most once an hour");
		// Any two automatic messages at least 3 s apart.
		assertTrue(assist.incoming("You left the party.", s, 501_000, WORLD, "me").commands.isEmpty() == false);
		assertTrue(assist.incoming("[VIP] alex joined the guild!", s, 502_000, WORLD, "me").commands.isEmpty());
	}
}

package com.flintclient.client.control.model.mods;

import com.flintclient.client.control.hud.Anchor;
import com.flintclient.client.control.hud.HudPlacement;
import com.flintclient.client.control.model.BoolSetting;
import com.flintclient.client.control.model.Category;
import com.flintclient.client.control.model.FloatSetting;
import com.flintclient.client.control.model.IconId;
import com.flintclient.client.control.model.IntSetting;
import com.flintclient.client.control.model.ModuleDescriptor;
import com.flintclient.client.control.model.ModuleDescriptor.Requirement;
import com.flintclient.client.control.model.OptionSetting;
import java.util.ArrayList;
import java.util.List;

/**
 * Flint 1.0.8's training and insight modules: Fight Review (what went right and wrong in the fight you just had), Lag Source
 * (who caused the hitch you just felt), Fight Progress (whether you're getting better, fight after fight) and Fight Highlights
 * (Recap keeps your best moments by itself). Each only reads what the client already knows and shows it after the fact; none of
 * them changes how you fight or what the server sees.
 */
public final class TrainingMods {
	private TrainingMods() {
	}

	/**
	 * Every module here, in menu order (Fight Review and Fight Progress only in a release built with them,
	 * {@link com.flintclient.client.FlintFeatures#FIGHT_TOOLS}; Fight Highlights only with Recap).
	 */
	public static List<ModuleDescriptor> all() {
		List<ModuleDescriptor> all = new ArrayList<>();
		boolean fightTools = com.flintclient.client.FlintFeatures.FIGHT_TOOLS;
		if (fightTools) {
			all.add(FightReview.DESCRIPTOR);
		}
		all.add(LagSource.DESCRIPTOR);
		if (fightTools) {
			all.add(FightProgress.DESCRIPTOR);
		}
		if (com.flintclient.client.FlintFeatures.RECAP) {
			all.add(FightHighlights.DESCRIPTOR);
		}
		return all;
	}

	public static final class FightReview {
		public static final String ID = "fight_review";
		public static final FloatSetting SHOW_FOR = new FloatSetting("displayTime", "Show for", "How long the review stays after a fight", 10,
			4, 30, 1, " s");
		public static final BoolSetting PLAYERS_ONLY = new BoolSetting("playersOnly", "Players only",
			"Review fights with players; off: mobs too", true);
		public static final BoolSetting TIP = new BoolSetting("tip", "Coaching tip", "One thing to work on, from the fight's own numbers", true);
		public static final BoolSetting TIMELINE = new BoolSetting("timeline", "Hit timeline", "Every hit of the fight, yours above, theirs below",
			true);
		public static final ModuleDescriptor DESCRIPTOR = ModuleDescriptor.builder(ID, "Fight Review",
				"After each fight: your hits, combos, sprint resets and one thing to work on")
			.keywords("fight", "review", "debrief", "stats", "pvp", "w-tap", "wtap", "sprint reset", "combo", "coach", "training", "analysis")
			.icon(IconId.MOUSE).category(Category.COMBAT)
			.section("Review", SHOW_FOR, PLAYERS_ONLY, TIP, TIMELINE)
			.hud(HudPlacement.of(Anchor.RIGHT, 6, 0)).needs(Requirement.WORLD)
			.note("Shows once a fight is over, never during it. Sprint resets: of your hits that followed another within 1.5 s, how many "
				+ "carried sprint knockback (your sprint went off and on again after the last hit: holding sprint is no reset). Hit rhythm: "
				+ "the time between your hits in a combo (500 ms is the fastest a target can be hurt). Only your own client's view: your "
				+ "clicks, your sprint, and the hits and deaths the server confirmed.")
			.build();

		private FightReview() {
		}
	}

	public static final class LagSource {
		public static final String ID = "lag_source";
		public static final IntSetting MIN_HITCH = new IntSetting("minHitch", "Name hitches from",
			"Shorter hitches aren't named", 150, 50, 1000, 25, " ms");
		public static final FloatSetting SHOW_FOR = new FloatSetting("displayTime", "Show for", null, 5, 2, 15, 0.5F, " s");
		public static final BoolSetting PC = new BoolSetting("pc", "Your PC's hitches", "Frames that took far longer than usual", true);
		public static final BoolSetting CONNECTION = new BoolSetting("connection", "Connection", "Nothing arriving from the server, ping jumps",
			true);
		public static final BoolSetting SERVER = new BoolSetting("server", "Server", "The server freezing or ticking slowly", true);
		public static final ModuleDescriptor DESCRIPTOR = ModuleDescriptor.builder(ID, "Lag Source",
				"Name the cause of each lag spike: your PC, your connection or the server")
			.keywords("lag", "spike", "stutter", "hitch", "ping", "tps", "connection", "server", "network", "freeze", "garbage", "memory")
			.icon(IconId.SIGNAL).category(Category.PERFORMANCE)
			.section("Lag Source", MIN_HITCH, SHOW_FOR)
			.section("Name", PC, CONNECTION, SERVER)
			.hud(HudPlacement.of(Anchor.TOP, 0, 34)).needs(Requirement.WORLD)
			.note("Your PC: a frame took far longer than the ones around it (and whether Java's memory clean-up caused it). Connection: "
				+ "nothing arrived from the server, then the held-up packets came all at once, or the ping it reports jumped. Server: its "
				+ "own clock stood still too, or it keeps ticking slowly. Measured on your side only; it never sends anything.")
			.build();

		private LagSource() {
		}
	}

	public static final class FightProgress {
		public static final String ID = "fight_progress";
		public static final BoolSetting PLAYERS_ONLY = new BoolSetting("playersOnly", "Players only", "Keep fights with players; off: mobs too",
			true);
		public static final ModuleDescriptor DESCRIPTOR = ModuleDescriptor.builder(ID, "Fight Progress",
				"Whether you're getting better: your last 10 fights against the 10 before")
			.keywords("progress", "improve", "improvement", "trend", "history", "stats", "pvp", "sprint reset", "w-tap", "combo", "training",
				"coach", "practice")
			.icon(IconId.MOUSE).category(Category.COMBAT)
			.section("Progress", PLAYERS_ONLY)
			.note("Keeps each fight Fight Review would show as one line of numbers on your PC (no names, no servers): sprint resets, combos, "
				+ "hit rhythm, hits landed for each taken, click spread and what it said to work on. This page compares your last 10 "
				+ "fights with the 10 before and charts your last 20. The newest 300 are kept.")
			.build();

		private FightProgress() {
		}
	}

	public static final class FightHighlights {
		public static final String ID = "fight_highlights";
		public static final OptionSetting KEEP = new OptionSetting("keep", "Keep", "Which fights Recap saves by itself", 1, "kills", "Wins",
			"moments", "Wins and big combos", "all", "Every reviewed fight");
		public static final IntSetting MIN_COMBO = new IntSetting("minCombo", "Big combo", "A combo this long counts as a highlight", 5, 3, 15, 1,
			" hits");
		public static final BoolSetting PLAYERS_ONLY = new BoolSetting("playersOnly", "Players only", "Fights with players; off: mobs too", true);
		public static final ModuleDescriptor DESCRIPTOR = ModuleDescriptor.builder(ID, "Fight Highlights",
				"Recap keeps your best fights by itself, named for what happened")
			.keywords("highlights", "clips", "auto clip", "recap", "replay", "montage", "kill", "combo", "pvp", "medal")
			.icon(IconId.PIN).category(Category.COMBAT)
			.section("Highlights", KEEP, MIN_COMBO, PLAYERS_ONLY)
			.note("Needs Recap on: when a fight you'd want to keep ends, Recap saves it (the whole fight, up to Recap's clip length) as "
				+ "\"Won vs Steve · 6-hit combo\" in its library. The Recap button at the top of this menu opens it.")
			.build();

		private FightHighlights() {
		}
	}
}

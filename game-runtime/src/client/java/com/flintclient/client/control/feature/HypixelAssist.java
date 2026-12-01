package com.flintclient.client.control.feature;

import com.flintclient.client.control.model.BoolSetting;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.MoreMods.Hypixel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * The Hypixel mod's chat helpers beyond Auto GG and Auto Friend, for every line (1.8.9 included): the chat clean-up switches,
 * Auto GL / Anti GL, welcome back, the AFK reply, back to all chat, the private message ding and the guild messages. Only
 * Hypixel's own lines start an automatic message (a player's chat line, which starts with their tags and name, never does), every
 * automatic message is off until turned on, and they are spaced out: at least {@link #MIN_GAP_MS} between any two, and each kind
 * (and each player) has its own longer gap, so nothing a server or a player repeats can make you flood chat. No Minecraft classes.
 */
public final class HypixelAssist {
	/** The least time between any two automatic messages from these helpers. */
	public static final long MIN_GAP_MS = 3_000;
	static final long GL_GAP_MS = 30_000;
	static final long WB_GAP_MS = 10 * 60_000;
	static final long AFK_GAP_MS = 5 * 60_000;
	static final long SWAP_GAP_MS = 5_000;
	static final long WELCOME_GAP_MS = 10 * 60_000;
	static final long SHARE_GAP_MS = 60_000;
	static final long THANKS_GAP_MS = 60 * 60_000;

	/** The chat clean-up kinds, in {@link Hypixel#cleanupSwitches()} order. */
	public enum Cleanup {
		ADS, BEDWARS_ADS, TIPS, ANNOUNCEMENTS, KARMA, TIP_REPLIES, STATS_LINKS, REWARDS, SPAM_CURSE, DISCORD_WARNING, ONLINE_STATUS, REPLAY,
		SEASONAL, SOUL_WELL, TICKET_MACHINE, HOT_POTATO, HYPE, FISHING, QUESTS, GIFTS, SHOUTS, SKYBLOCK_WELCOME, GUILD_MOTD
	}

	/** What one incoming message does: hidden or not, the commands to send (without the slash), a ding. */
	public static final class Outcome {
		public boolean hide;
		public boolean ding;
		public final List<String> commands = new ArrayList<>(2);
	}

	private static final String[] CHANNELS = {"Party > ", "Guild > ", "Officer > ", "Co-op > ", "Friend > ", "From ", "To "};
	private static final Pattern GL_WORDS = Pattern.compile("(?:gl|glhf|gl hf|gl all|gl everyone|good luck(?: all| everyone)?(?: have fun)?)[!.]*",
		Pattern.CASE_INSENSITIVE);
	private static final Pattern COUNTDOWN = Pattern.compile("^The game starts in (\\d{1,2}) seconds?!$");
	private static final Pattern PM = Pattern.compile("^From (?:\\[[^\\]]{1,24}\\] )?(\\w{1,16}): ");
	private static final Pattern COMES_ONLINE = Pattern.compile("^(Guild|Friend) > (\\w{1,16}) joined\\.$");
	private static final Pattern GOES = Pattern.compile("^Guild > \\w{1,16} (?:joined|left)\\.$");
	private static final Pattern GUILD_JOIN = Pattern.compile("^(?:\\[[^\\]]{1,24}\\] )?(\\w{1,16}) joined the guild!$");
	private static final Pattern ACHIEVEMENT = Pattern.compile("^>>\\s+Achievement Unlocked: (.{1,64}?)\\s+<<$");
	private static final Pattern LEVEL_UP = Pattern.compile("You are now Hypixel Level (\\d{1,4})!");
	private static final Pattern KARMA = Pattern.compile("^\\+[\\d,]+ Karma!?$");
	private static final Pattern REWARD = Pattern.compile("^\\+[\\d,.]+ (.{1,48})$");
	private static final Pattern REWARD_WORDS = Pattern.compile("\\b(?:coins?|tokens?|experience|exp|xp|silver)\\b", Pattern.CASE_INSENSITIVE);
	private static final Pattern BW_WORDS = Pattern.compile("\\b(?:bw|bedwars|bed wars)\\b", Pattern.CASE_INSENSITIVE);
	private static final Pattern RECRUIT_WORDS = Pattern.compile("\\b(?:need|needs|lf|lfp|looking for|party|join|pm|dm|anyone|who wants)\\b",
		Pattern.CASE_INSENSITIVE);
	private static final Pattern QUEST = Pattern.compile("^(?:Daily|Weekly|Monthly) Quest: .{1,80} Completed!?$");
	private static final Pattern GUILD_MOTD = Pattern.compile("(?m)^\\s*Guild Name: ");
	private static final String[] AD_MARKS = {"discord.gg", "discord.com/invite", "youtube.com", "youtu.be", "twitch.tv", "/visit ", "/p join",
		"/party join", "/g join", "/guild join", "/ah "};
	private static final String[] TIP_REPLIES = {"You tipped ", "You already tipped", "You've already tipped", "You can't tip ",
		"No one has a network booster active", "That player is not online", "You were tipped by "};

	private final Map<String, Long> sent = new HashMap<>();
	private long lastSent = Long.MIN_VALUE;
	private @Nullable Object glWorld;
	private double x = Double.NaN;
	private double y;
	private double z;
	private float yaw;
	private float pitch;
	private long lastMove;

	/** Your position and look this tick (the AFK reply's clock). */
	public void moved(double nx, double ny, double nz, float nyaw, float npitch, long now) {
		if (Double.isNaN(x) || nx != x || ny != y || nz != z || nyaw != yaw || npitch != pitch) {
			x = nx;
			y = ny;
			z = nz;
			yaw = nyaw;
			pitch = npitch;
			lastMove = now;
		}
	}

	/** Whether you haven't moved or looked around for {@code minutes}. */
	public boolean away(long now, int minutes) {
		return !Double.isNaN(x) && now - lastMove >= minutes * 60_000L;
	}

	/** Left Hypixel: forgets who was greeted, the game's GL and the AFK clock. */
	public void reset() {
		sent.clear();
		glWorld = null;
		x = Double.NaN;
	}

	/**
	 * One incoming message ({@code raw}: formatting stripped, spaces and line breaks kept) on Hypixel with the mod's {@code s}: what it
	 * does. {@code world} is the world you are in (Auto GL once per game), {@code me} your name.
	 */
	public Outcome incoming(String raw, ModuleState s, long now, @Nullable Object world, @Nullable String me) {
		Outcome out = new Outcome();
		List<String> lines = lines(raw);
		if (lines.isEmpty()) {
			return out;
		}
		String first = lines.get(0);
		// "Guild > Notch joined." starts like guild chat but is the server's (a member's guild chat has their name and a colon).
		boolean player = isPlayer(raw, first) && !COMES_ONLINE.matcher(first).matches() && !GOES.matcher(first).matches();
		// Clean-up: hidden when its first line is one of the kinds switched on.
		BoolSetting[] switches = Hypixel.cleanupSwitches();
		for (Cleanup kind : Cleanup.values()) {
			if (s.bool(switches[kind.ordinal()]) && matches(kind, raw, first, player)) {
				out.hide = true;
				return out;
			}
		}
		if (!s.bool(Hypixel.GUILD_MESSAGES) && GOES.matcher(first).matches()) {
			out.hide = true;
			return out;
		}
		if (s.bool(Hypixel.ANTI_GL) && isGlLine(first)) {
			out.hide = true;
			return out;
		}
		if (player) {
			// Nothing a player types starts an automatic message, except a private message (the AFK reply, the ding).
			Matcher pm = PM.matcher(first);
			if (pm.find()) {
				String from = pm.group(1);
				if (s.bool(Hypixel.PM_SOUND)) {
					out.ding = true;
				}
				if (s.bool(Hypixel.AFK_REPLY) && !from.equalsIgnoreCase(me) && away(now, s.integer(Hypixel.AFK_MINUTES))) {
					send(out, "afk:" + lower(from), AFK_GAP_MS, now, "msg " + from + " " + clean(s.text(Hypixel.AFK_TEXT)));
				}
			}
			return out;
		}
		for (String line : lines) {
			automate(out, line, s, now, world, me);
		}
		return out;
	}

	private void automate(Outcome out, String line, ModuleState s, long now, @Nullable Object world, @Nullable String me) {
		if (s.bool(Hypixel.AUTO_GL) && world != null && world != glWorld) {
			Matcher m = COUNTDOWN.matcher(line);
			if (m.matches() && Integer.parseInt(m.group(1)) <= 5) {
				String command = HypixelChat.ggCommand(s.text(Hypixel.GL_TEXT));
				if (command != null && send(out, "gl", GL_GAP_MS, now, command)) {
					glWorld = world;
				}
			}
		}
		if (s.bool(Hypixel.AUTO_WB)) {
			Matcher m = COMES_ONLINE.matcher(line);
			String text = clean(s.text(Hypixel.WB_TEXT));
			if (m.matches() && !text.isEmpty() && !m.group(2).equalsIgnoreCase(me)) {
				String who = m.group(2);
				String command = m.group(1).equals("Guild") ? "gc " + text + " " + who : "msg " + who + " " + text;
				send(out, "wb:" + lower(who), WB_GAP_MS, now, command);
			}
		}
		if (s.bool(Hypixel.CHAT_SWAP) && (line.equals("You left the party.") || line.startsWith("The party was disbanded")
			|| line.endsWith(" has disbanded the party!") || line.startsWith("You have been kicked from the party"))) {
			send(out, "swap", SWAP_GAP_MS, now, "chat a");
		}
		if (s.bool(Hypixel.GUILD_WELCOME)) {
			Matcher m = GUILD_JOIN.matcher(line);
			if (m.matches() && !m.group(1).equalsIgnoreCase(me)) {
				send(out, "welcome:" + lower(m.group(1)), WELCOME_GAP_MS, now, "gc Welcome to the guild, " + m.group(1) + "!");
			}
		}
		if (s.bool(Hypixel.SHARE_ACHIEVEMENTS)) {
			Matcher m = ACHIEVEMENT.matcher(line);
			if (m.matches()) {
				send(out, "achievement", SHARE_GAP_MS, now, "gc I just unlocked the achievement " + m.group(1) + "!");
			}
		}
		if (s.bool(Hypixel.SHARE_LEVEL_UP)) {
			Matcher m = LEVEL_UP.matcher(line);
			if (m.find()) {
				send(out, "level", SHARE_GAP_MS, now, "gc I just reached Hypixel Level " + m.group(1) + "!");
			}
		}
		if (s.bool(Hypixel.THANK_WATCHDOG) && line.startsWith("[WATCHDOG ANNOUNCEMENT]")) {
			send(out, "watchdog", THANKS_GAP_MS, now, "ac Thanks Watchdog!");
		}
	}

	/** Queues {@code command} unless any automatic message went out in the last {@link #MIN_GAP_MS} or {@code key}'s did within {@code gap}. */
	private boolean send(Outcome out, String key, long gap, long now, String command) {
		if (lastSent != Long.MIN_VALUE && now - lastSent < MIN_GAP_MS) {
			return false;
		}
		Long last = sent.get(key);
		if (last != null && now - last < gap) {
			return false;
		}
		if (sent.size() > 256) {
			sent.clear();
		}
		sent.put(key, now);
		lastSent = now;
		out.commands.add(command);
		return true;
	}

	/** Whether a clean-up kind matches a message ({@code first}: its first line with text; {@code player}: a player wrote it). */
	static boolean matches(Cleanup kind, String raw, String first, boolean player) {
		switch (kind) {
			case ADS:
				return player && isPublic(first) && containsAny(lower(first), AD_MARKS);
			case BEDWARS_ADS: {
				if (!player || !isPublic(first)) {
					return false;
				}
				String said = said(first);
				return BW_WORDS.matcher(said).find() && RECRUIT_WORDS.matcher(said).find();
			}
			case SHOUTS:
				// A shout is a player's line, behind the server's [SHOUT] tag.
				return first.startsWith("[SHOUT]");
			default:
				break;
		}
		if (player) {
			return false;
		}
		String low = lower(first);
		return switch (kind) {
			case TIPS -> low.startsWith("tip:") || low.startsWith("[tip]");
			case ANNOUNCEMENTS -> first.startsWith("[ANNOUNCEMENT]") || low.contains("click here to vote") || low.startsWith("vote for ");
			case KARMA -> KARMA.matcher(first).matches();
			case TIP_REPLIES -> startsWithAny(first, TIP_REPLIES);
			case STATS_LINKS -> low.contains("to view the stats of your");
			case REWARDS -> {
				Matcher m = REWARD.matcher(first);
				yield m.matches() && REWARD_WORDS.matcher(m.group(1)).find() && !KARMA.matcher(first).matches();
			}
			case SPAM_CURSE -> low.contains("curse of spam");
			case DISCORD_WARNING -> low.contains("be mindful of discord links");
			case ONLINE_STATUS -> low.startsWith("reminder: your online status");
			case REPLAY -> first.startsWith("This game has been recorded");
			case SEASONAL -> low.contains("event silver") || low.contains("event experience") || low.contains("event exp") || low.startsWith(
				"you found a gift");
			case SOUL_WELL -> low.contains("soul well");
			case TICKET_MACHINE -> low.contains("ticket machine");
			case HOT_POTATO -> low.contains("hot potato");
			case HYPE -> low.contains("hype limit");
			case FISHING -> low.startsWith("you caught ") || low.contains(" caught a ") && low.contains("fish") || low.contains("while fishing");
			case QUESTS -> QUEST.matcher(first).matches() || first.startsWith("Quest Started") || first.startsWith("Quest Completed");
			case GIFTS -> low.contains(" gifted the ") || low.contains("ranks so far") || low.contains("gifted ranks");
			case SKYBLOCK_WELCOME -> first.startsWith("Welcome to Hypixel SkyBlock");
			case GUILD_MOTD -> GUILD_MOTD.matcher(raw).find();
			default -> false;
		};
	}

	/** Another player saying only good luck (gl, glhf, good luck): Anti GL hides it. */
	public static boolean isGlLine(String text) {
		String t = text.trim();
		if (!HypixelChat.isPlayerChat(t) || !isPublic(t)) {
			return false;
		}
		return GL_WORDS.matcher(said(t).trim()).matches();
	}

	/** The message's lines with text: trimmed, the separator lines (dashes, bars) dropped. */
	static List<String> lines(String raw) {
		List<String> out = new ArrayList<>(2);
		for (String line : raw.split("\n", 16)) {
			String t = line.trim();
			if (!t.isEmpty() && !separator(t)) {
				out.add(t);
			}
		}
		return out;
	}

	private static boolean separator(String t) {
		for (int i = 0; i < t.length(); i++) {
			char c = t.charAt(i);
			if (c != '-' && c != '▬' && c != '=' && c != '━' && c != '─') {
				return false;
			}
		}
		return true;
	}

	/** Whether a player wrote the message: its first line with text is a player's (a centred server line, with spaces before it, is not). */
	private static boolean isPlayer(String raw, String first) {
		for (String line : raw.split("\n", 16)) {
			if (line.trim().equals(first)) {
				return HypixelChat.isPlayerChat(line);
			}
		}
		return HypixelChat.isPlayerChat(first);
	}

	/** Not a private, party, guild or friend line. */
	private static boolean isPublic(String line) {
		return !startsWithAny(line, CHANNELS);
	}

	/** What a player's line says, after their tags and name. */
	private static String said(String line) {
		int colon = line.indexOf(": ");
		return colon < 0 ? line : line.substring(colon + 2);
	}

	private static boolean containsAny(String text, String[] marks) {
		for (String mark : marks) {
			if (text.contains(mark)) {
				return true;
			}
		}
		return false;
	}

	private static boolean startsWithAny(String text, String[] marks) {
		for (String mark : marks) {
			if (text.startsWith(mark)) {
				return true;
			}
		}
		return false;
	}

	/** A text to send: one line, no slash command smuggled in, at most Minecraft's 256 characters with room for the command. */
	private static String clean(String text) {
		String t = text.replace('\n', ' ').replace('\r', ' ').trim();
		while (t.startsWith("/")) {
			t = t.substring(1).trim();
		}
		return t.length() > 200 ? t.substring(0, 200) : t;
	}

	private static String lower(String text) {
		return text.toLowerCase(Locale.ROOT);
	}
}

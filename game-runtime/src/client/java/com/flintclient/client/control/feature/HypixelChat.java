package com.flintclient.client.control.feature;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * What the Hypixel mod trusts in chat. Its automations send commands, so they only run on Hypixel itself and only for
 * Hypixel's own lines: a friend request is a line that starts with "Friend request from", which a player's chat line
 * (it starts with their name) can't, and requests are accepted at most once every {@link #ACCEPT_GAP_MS}, so text a
 * player or a server repeats can't make you send command after command. No Minecraft classes.
 */
public final class HypixelChat {
	/** The least time between two automatic friend accepts. */
	public static final long ACCEPT_GAP_MS = 2_000;

	private static final Pattern HOST = Pattern.compile("[a-z0-9.-]{1,253}");
	private static final Pattern FRIEND_REQUEST = Pattern.compile("^\\s*Friend request from (?:\\[[^\\]]+\\] )?(\\w{1,16})\\b", Pattern.MULTILINE);

	/** A player's chat line: any rank, level or team tags in brackets, then a name and a colon (or a plain server's "<name> "). */
	private static final Pattern PLAYER_LINE = Pattern.compile("^(?:<\\w{1,16}> |(?:\\[[^\\]]{1,24}\\] ?)*\\w{1,16}(?: \\[[^\\]]{1,24}\\])?: )");
	/** The private, party, guild and friend channels: a player's words, whatever follows. */
	private static final String[] PLAYER_CHANNELS = {"Party > ", "Guild > ", "Officer > ", "Co-op > ", "Friend > ", "From ", "To "};
	/** Another player's GG: tags, a name, then gg (gg, ggs, gg wp, good game) and nothing else but ! or . */
	private static final Pattern GG_LINE = Pattern.compile("^(?:\\[[^\\]]{1,24}\\] ?)*\\w{1,16}(?: \\[[^\\]]{1,24}\\])?: (?:ggs?(?: wp)?|good game)[!.]*$",
		Pattern.CASE_INSENSITIVE);
	/** The lines in Hypixel's end-of-game summary that start Auto GG. */
	private static final String[] GAME_OVER = {"Reward Summary", "1st Killer - ", "Winner: ", "WINNER!", "Winners: ", "1st Place - "};

	private long lastAccept = Long.MIN_VALUE;

	/**
	 * Auto GG's one pending GG: started by a game's end, sent after the delay, at most one every {@link #GAP_MS}. It belongs to
	 * the world the game ended in: a world change (sent to a lobby, into the next game) or leaving the server drops it, so a GG
	 * never lands in the next lobby.
	 */
	public static final class PendingGg {
		/** The least time between two Auto GGs. */
		public static final long GAP_MS = 10_000;

		private int ticks = -1;
		private @Nullable Object world;
		private long last = Long.MIN_VALUE;

		/** A game ended in {@code world} at {@code now} (ms): the GG goes in {@code delayTicks} ticks; false when one is pending or too soon. */
		public boolean start(@Nullable Object world, int delayTicks, long now) {
			if (ticks >= 0 || world == null || last != Long.MIN_VALUE && now - last <= GAP_MS) {
				return false;
			}
			ticks = Math.max(1, delayTicks);
			this.world = world;
			last = now;
			return true;
		}

		/** One game tick, in {@code world} (null: no world, left the server): true when the GG is to be sent now. */
		public boolean tick(@Nullable Object world) {
			if (ticks < 0) {
				return false;
			}
			if (world == null || world != this.world) {
				cancel();
				return false;
			}
			if (--ticks > 0) {
				return false;
			}
			cancel();
			return true;
		}

		/** Drops a pending GG (the mod or Auto GG turned off, not on Hypixel any more). */
		public void cancel() {
			ticks = -1;
			world = null;
		}

		/** Whether a GG is waiting to be sent. */
		public boolean pending() {
			return ticks >= 0;
		}
	}

	/**
	 * Whether a chat line ({@code text}: formatting stripped, spaces kept) was written by a player: a line in public, team,
	 * party, guild or private chat. Hypixel's own end-of-game summary lines are centred, so they start with spaces, which a
	 * player's line (it starts with their tags or name) never does.
	 */
	public static boolean isPlayerChat(String text) {
		if (text.isEmpty() || Character.isWhitespace(text.charAt(0))) {
			return false;
		}
		for (String channel : PLAYER_CHANNELS) {
			if (text.startsWith(channel)) {
				return true;
			}
		}
		return PLAYER_LINE.matcher(text).find();
	}

	/** Whether a kill line names you as the killer (OOF): your whole name after " by ", or the line ending " NAME.". */
	public static boolean killedByYou(String text, String me) {
		if (me.isEmpty()) {
			return false;
		}
		// " by NAME" with your whole name (not "Steve123" for Steve), or a line ending " NAME.".
		String by = " by " + me;
		for (int at = text.indexOf(by); at >= 0; at = text.indexOf(by, at + 1)) {
			int end = at + by.length();
			if (end == text.length() || !nameChar(text.charAt(end))) {
				return true;
			}
		}
		return text.endsWith(" " + me + ".");
	}

	private static boolean nameChar(char c) {
		return c == '_' || c >= '0' && c <= '9' || c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
	}

	/** Whether a line ({@code text}: formatting stripped, spaces kept) is Hypixel saying a game ended: Auto GG's cue. */
	public static boolean isGameOver(String text) {
		String line = text.trim();
		for (String marker : GAME_OVER) {
			// "Winner: Red Team" on its own reads like a player called Winner talking: it is Hypixel's.
			if (line.startsWith(marker)) {
				return true;
			}
		}
		if (isPlayerChat(text)) {
			return false;
		}
		for (String marker : GAME_OVER) {
			if (text.contains(marker)) {
				return true;
			}
		}
		return false;
	}

	/** Whether a line ({@code text}: formatting stripped) is another player saying only GG: Anti GG hides it. */
	public static boolean isGgLine(String text) {
		return GG_LINE.matcher(text.trim()).matches();
	}

	/**
	 * The command that sends Auto GG's {@code text} to everyone in the game ({@code ac <text>}, Hypixel's all-chat), so a
	 * {@code /chat party} or {@code /chat guild} setting never takes it; a text that already is a command ({@code /...}) is kept
	 * as typed. Without the slash; null for an empty text.
	 */
	public static @Nullable String ggCommand(String text) {
		String t = text.trim();
		if (t.isEmpty()) {
			return null;
		}
		return t.startsWith("/") ? t.substring(1).trim() : "ac " + t;
	}

	/** Whether a server address ({@code mc.hypixel.net}, {@code hypixel.net:25565}) is Hypixel's own. */
	public static boolean isHypixel(@Nullable String address) {
		if (address == null) {
			return false;
		}
		String host = address.strip().toLowerCase(Locale.ROOT);
		int port = host.lastIndexOf(':');
		if (port >= 0 && host.indexOf(':') == port) {
			host = host.substring(0, port);
		}
		if (host.endsWith(".")) {
			host = host.substring(0, host.length() - 1);
		}
		return HOST.matcher(host).matches() && (host.equals("hypixel.net") || host.endsWith(".hypixel.net"));
	}

	/** Who sent the friend request in Hypixel's message {@code text} (formatting already stripped), else null. */
	public static @Nullable String friendRequestSender(String text) {
		Matcher m = FRIEND_REQUEST.matcher(text);
		return m.find() ? m.group(1) : null;
	}

	/** Whether to accept a request at {@code now} (milliseconds); true marks it accepted. */
	public boolean mayAccept(long now) {
		if (lastAccept != Long.MIN_VALUE && now - lastAccept < ACCEPT_GAP_MS) {
			return false;
		}
		lastAccept = now;
		return true;
	}
}

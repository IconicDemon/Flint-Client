package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.HypixelAssist;
import com.flintclient.client.control.feature.HypixelChat;
import com.flintclient.client.control.model.mods.MoreMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.options.ServerListEntry;
import net.minecraft.client.sound.instance.SimpleSoundInstance;
import net.minecraft.resource.Identifier;

/**
 * The Hypixel helpers on 1.8.9, as on the other lines: Auto Friend (accepts friend requests), friend join and leave messages
 * hidden when asked, Auto Tip ({@code /tip all} on the interval), Auto GG (the GG text a moment after a game ends), Anti GG (other
 * players' GG lines hidden), Anti Lobby Join (the "joined the lobby" lines hidden) and the Oof sound on your kill. They only act on
 * Hypixel (hypixel.net), and only on Hypixel's own lines ({@link HypixelChat}). Chat lines reach {@link #incoming} from
 * {@code mixin/Hypixel189Mixin}, on the game thread.
 */
public final class Hypixel extends Module {
	/** 1.8.9's hurt sound (the newer lines play entity.player.hurt). */
	private static final Identifier OOF = new Identifier("game.player.hurt");
	/** 1.8.9's note block pling, the private message ding. */
	private static final Identifier DING = new Identifier("note.pling");

	public final Setting.Bool autoFriend = bool(MoreMods.Hypixel.AUTO_FRIEND);
	public final Setting.Bool friendMessages = bool(MoreMods.Hypixel.FRIEND_MESSAGES);
	public final Setting.Bool autoTip = bool(MoreMods.Hypixel.AUTO_TIP);
	public final Setting.Int tipInterval = integer(MoreMods.Hypixel.TIP_INTERVAL);
	public final Setting.Bool autoGg = bool(MoreMods.Hypixel.AUTO_GG);
	public final Setting.Int ggDelay = integer(MoreMods.Hypixel.GG_DELAY);
	public final Setting.Bool antiGg = bool(MoreMods.Hypixel.ANTI_GG);
	public final Setting.Bool antiLobbyJoin = bool(MoreMods.Hypixel.ANTI_LOBBY_JOIN);
	public final Setting.Bool oof = bool(MoreMods.Hypixel.OOF);
	public final Setting.Int oofVolume = integer(MoreMods.Hypixel.OOF_VOLUME);

	/** QA only: counts this world as Hypixel (a singleplayer tour can't join it). */
	public static boolean qaOnHypixel;

	private final HypixelChat chat = new HypixelChat();
	private long nextTip;
	private final HypixelChat.PendingGg gg = new HypixelChat.PendingGg();
	/** The chat clean-up, Auto GL / Anti GL and the other helpers (shared with the other lines). */
	private final HypixelAssist assist = new HypixelAssist();

	public final Setting.Bool stats = bool(MoreMods.Hypixel.STATS);
	public final Setting.Bool statsNametags = bool(MoreMods.Hypixel.STATS_NAMETAGS);
	public final Setting.Bool statsTab = bool(MoreMods.Hypixel.STATS_TAB);
	public final Setting.Bool statsLevel = bool(MoreMods.Hypixel.STATS_LEVEL);
	public final Setting.Bool statsBedwars = bool(MoreMods.Hypixel.STATS_BEDWARS);
	public final Setting.Bool statsSkywars = bool(MoreMods.Hypixel.STATS_SKYWARS);
	public final Setting.Bool statsDuels = bool(MoreMods.Hypixel.STATS_DUELS);

	public Hypixel() {
		super(MoreMods.Hypixel.ID, "hypixel");
		reads(MoreMods.Hypixel.GG_TEXT);
		// The helpers read these straight from the shared state, so the shared menu shows and edits them on 1.8.9 too.
		reads(MoreMods.Hypixel.AUTO_GL, MoreMods.Hypixel.GL_TEXT, MoreMods.Hypixel.ANTI_GL, MoreMods.Hypixel.AUTO_WB, MoreMods.Hypixel.WB_TEXT,
			MoreMods.Hypixel.AFK_REPLY, MoreMods.Hypixel.AFK_MINUTES, MoreMods.Hypixel.AFK_TEXT, MoreMods.Hypixel.CHAT_SWAP, MoreMods.Hypixel.PM_SOUND,
			MoreMods.Hypixel.GUILD_WELCOME, MoreMods.Hypixel.SHARE_ACHIEVEMENTS, MoreMods.Hypixel.SHARE_LEVEL_UP, MoreMods.Hypixel.THANK_WATCHDOG,
			MoreMods.Hypixel.GUILD_MESSAGES);
		reads(MoreMods.Hypixel.cleanupSwitches());
		reads(MoreMods.Hypixel.API_KEY);
	}

	/**
	 * Player stats before a name, for a nametag ({@code tab} false) or the player list: "§6Lv 152 · 31✫ §7| ", or "" while the
	 * stats are off, unknown or you aren't on Hypixel ({@code feature/HypixelStats}, as on every line).
	 */
	public String statsPrefix(java.util.UUID player, boolean tab) {
		try {
			if (player == null || !enabled() || !stats.on() || !(tab ? statsTab : statsNametags).on() || !onHypixel(Minecraft.getInstance())) {
				return "";
			}
			com.flintclient.client.control.feature.HypixelStats.Stats known = com.flintclient.client.control.feature.HypixelStats.get(player,
				state().text(MoreMods.Hypixel.API_KEY));
			if (known == null) {
				return "";
			}
			String line = com.flintclient.client.control.feature.HypixelStats.line(known, statsLevel.on(), statsBedwars.on(), statsSkywars.on(),
				statsDuels.on());
			return line.isEmpty() ? "" : "§6" + line + " §7| §r";
		} catch (RuntimeException e) {
			return "";
		}
	}

	/** Whether you are on Hypixel. */
	public static boolean onHypixel(Minecraft mc) {
		if (qaOnHypixel) {
			return true;
		}
		ServerListEntry server = mc.getCurrentServerEntry();
		return server != null && !mc.isIntegratedServerRunning() && HypixelChat.isHypixel(server.ip);
	}

	@Override
	protected void onDisable() {
		gg.cancel();
		assist.reset();
	}

	@Override
	public void tick() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.getNetworkHandler() == null || !onHypixel(mc)) {
			gg.cancel();
			nextTip = 0;
			assist.reset();
			return;
		}
		long now = System.currentTimeMillis();
		// The AFK reply's clock: when you last moved or looked around.
		assist.moved(mc.player.x, mc.player.y, mc.player.z, mc.player.yaw, mc.player.pitch, now);
		if (autoTip.on()) {
			if (nextTip == 0) {
				// The first tip a minute after you arrive.
				nextTip = now + 60_000;
			} else if (now >= nextTip) {
				send(mc, "/tip all");
				nextTip = now + tipInterval.value() * 1000L;
			}
		}
		// A world change (sent to a lobby, into the next game) drops a pending GG, so it never lands in the wrong chat.
		if (gg.tick(mc.world) && autoGg.on()) {
			// To all chat, so a /chat party or /chat guild setting never takes it.
			String command = HypixelChat.ggCommand(state().text(MoreMods.Hypixel.GG_TEXT));
			if (command != null) {
				send(mc, "/" + command);
			}
		}
	}

	/** 1.8.9 sends commands as chat starting with a slash. */
	private static void send(Minecraft mc, String text) {
		if (mc.player != null) {
			mc.player.sendChat(text);
		}
	}

	/**
	 * A chat line on its way into your chat ({@code text}: formatting already stripped): whether to hide it (Anti GG, Anti Lobby
	 * Join, friend messages), and what it starts (Auto GG at a game's end, Auto Friend on a request, the oof on your kill).
	 */
	public boolean incoming(String text) {
		Minecraft mc = Minecraft.getInstance();
		if (!enabled() || !onHypixel(mc)) {
			return false;
		}
		String raw = text;
		text = text.trim();
		if (hides(text, antiLobbyJoin.on(), antiGg.on(), friendMessages.on())) {
			return true;
		}
		long now = System.currentTimeMillis();
		// Only Hypixel's own summary line (spaces kept): a player typing "Winner: me" doesn't start it.
		if (autoGg.on() && !gg.pending() && gameOver(raw)) {
			gg.start(mc.world, ggDelay.value(), now);
		}
		if (autoFriend.on()) {
			// Only Hypixel's own request line counts (a player's chat line can't start one), at most one accept every 2 s.
			String sender = HypixelChat.friendRequestSender(text);
			if (sender != null && chat.mayAccept(now)) {
				send(mc, "/friend accept " + sender);
			}
		}
		// Chat clean-up, Anti GL and the helpers' automatic messages (each spaced out, only on Hypixel's own lines).
		HypixelAssist.Outcome out = assist.incoming(raw, state(), now, mc.world, mc.player != null ? mc.player.getName() : null);
		for (String command : out.commands) {
			send(mc, "/" + command);
		}
		if (out.ding && mc.player != null) {
			mc.getSoundManager().play(new SimpleSoundInstance(DING, 0.6F, 1.0F, (float) mc.player.x, (float) mc.player.y, (float) mc.player.z));
		}
		if (out.hide) {
			return true;
		}
		if (oof.on() && mc.player != null && yourKill(text, mc.player.getName())) {
			float volume = oofVolume.value() / 30.0F;
			mc.getSoundManager().play(new SimpleSoundInstance(OOF, volume, 1.0F, (float) mc.player.x, (float) mc.player.y, (float) mc.player.z));
		}
		return false;
	}

	/** Whether a Hypixel line is one of those hidden: lobby joins, other players' GG, friends joining or leaving. */
	public static boolean hides(String text, boolean antiLobbyJoin, boolean antiGg, boolean friendMessages) {
		if (antiLobbyJoin && (text.endsWith("joined the lobby!") || text.contains("spooked into the lobby") || text.endsWith("slid into the lobby!"))) {
			return true;
		}
		if (antiGg && HypixelChat.isGgLine(text)) {
			return true;
		}
		return !friendMessages && text.startsWith("Friend > ") && (text.endsWith(" joined.") || text.endsWith(" left."));
	}

	/** Whether a line (spaces kept) is Hypixel saying a game ended (Auto GG's cue), not a player's chat. */
	public static boolean gameOver(String text) {
		return HypixelChat.isGameOver(text);
	}

	/** Whether a kill line names {@code me} as the killer. */
	public static boolean yourKill(String text, String me) {
		return me != null && !me.isEmpty() && (text.contains(" by " + me) || text.endsWith(" " + me + "."));
	}
}

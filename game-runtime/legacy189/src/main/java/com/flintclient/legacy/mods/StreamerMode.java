package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.NameMask;
import com.flintclient.client.control.feature.StreamerMask;
import com.flintclient.client.control.model.mods.StreamerMods;
import com.flintclient.client.platform.HudData;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;

/**
 * Streamer Mode on 1.8.9, the shared module's backend: your name, the server's address, IPs and emails hidden in the tab list,
 * the scoreboard, chat and your own nametag; F3 with reduced info and the Coordinates HUD left out; Friends pop-ups held
 * ({@code FriendsClient}). 1.8.9 draws formatting-coded strings, so text goes through {@link StreamerMask#applyFormatted}; what a
 * string became is remembered (the tab list redraws every name every frame) until a setting or the server changes.
 */
public final class StreamerMode extends Module {
	public final Setting.Bool hideName = bool(StreamerMods.StreamerMode.HIDE_NAME);
	public final Setting.Bool hideServer = bool(StreamerMods.StreamerMode.HIDE_SERVER);
	public final Setting.Bool maskChat = bool(StreamerMods.StreamerMode.MASK_CHAT);
	public final Setting.Bool hideCoordinates = bool(StreamerMods.StreamerMode.HIDE_COORDS);
	public final Setting.Bool hideFriends = bool(StreamerMods.StreamerMode.HIDE_FRIENDS);

	private final Map<String, String> screen = new HashMap<String, String>();
	private long screenRevision = -1;
	private Object screenServer;

	public StreamerMode() {
		super(StreamerMods.StreamerMode.ID, "streamermode");
		reads(StreamerMods.StreamerMode.SHOWN_NAME);
	}

	/** Text the server shows on your screen (tab list, scoreboard): your name and addresses hidden. Render thread. */
	public String screen(String text) {
		if (text == null || text.isEmpty() || !enabled() || !hideName.on() && !hideServer.on()) {
			return text;
		}
		long revision = com.flintclient.legacy.shared.Shared.layout().revision();
		Object server = Minecraft.getInstance().getCurrentServerEntry();
		if (revision != screenRevision || server != screenServer) {
			screen.clear();
			screenRevision = revision;
			screenServer = server;
		}
		String known = screen.get(text);
		if (known == null) {
			known = masked(text, false);
			if (screen.size() > 512) {
				screen.clear();
			}
			screen.put(text, known);
		}
		return known;
	}

	/** A chat line as it arrives (formatting-coded): addresses, and your name, hidden. The same string when unchanged. */
	public String chat(String text) {
		if (!enabled() || !hideName.on() && !hideServer.on() && !maskChat.on()) {
			return text;
		}
		return masked(text, true);
	}

	/** Your own nametag's text. */
	public String ownName(String text) {
		return enabled() && hideName.on() ? masked(text, false) : text;
	}

	private String masked(String text, boolean chat) {
		Minecraft mc = Minecraft.getInstance();
		final Map<String, String> names = hideName.on() && mc.player != null
			? java.util.Collections.singletonMap(mc.player.getGameProfile().getName(), com.flintclient.client.control.feature.StreamerMode.shownName())
			: java.util.Collections.<String, String>emptyMap();
		final String server = HudData.serverAddress();
		return StreamerMask.applyFormatted(text,
			piece -> com.flintclient.client.control.feature.StreamerMode.mask(NameMask.apply(piece, names), server, chat));
	}
}

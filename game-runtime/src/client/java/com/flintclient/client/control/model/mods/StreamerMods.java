package com.flintclient.client.control.model.mods;

import com.flintclient.client.control.model.BoolSetting;
import com.flintclient.client.control.model.Category;
import com.flintclient.client.control.model.IconId;
import com.flintclient.client.control.model.ModuleDescriptor;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.SettingDescriptor;
import com.flintclient.client.control.model.TextSetting;
import org.jspecify.annotations.Nullable;

/**
 * Streamer Mode: one switch (or its key) that keeps what a stream or recording must never show off your screen: your name,
 * the server's address, IP and email addresses in chat, your coordinates, and Flint Friends pop-ups. Only your screen changes;
 * the server and other players are told nothing. The logic is {@code control.feature.StreamerMode} and {@code StreamerMask}.
 */
public final class StreamerMods {
	private StreamerMods() {
	}

	public static final class StreamerMode {
		public static final String ID = "streamer_mode";

		public static final BoolSetting HIDE_NAME = new BoolSetting("hideName", "Hide your name",
			"In the tab list, chat, the scoreboard and your own nametag", true);
		/** What your name shows as (Feather's Nick Hider says "You"). */
		public static final TextSetting SHOWN_NAME = new TextSetting("shownName", "Show your name as", null, "You", 16);
		public static final BoolSetting HIDE_SERVER = new BoolSetting("hideServer", "Hide server address",
			"In the tab list, the scoreboard, chat and the Server Address HUD", true);
		public static final BoolSetting MASK_CHAT = new BoolSetting("maskChat", "Hide IPs and emails in chat",
			"Any IP or email address in a message that arrives while it's on", true);
		public static final BoolSetting HIDE_COORDS = new BoolSetting("hideCoordinates", "Hide coordinates",
			"F3's position lines and the Coordinates HUD", true);
		public static final BoolSetting HIDE_FRIENDS = new BoolSetting("hideFriendPopups", "Hide Friends pop-ups",
			"Messages, invites and requests wait in the Friends window", true);

		public static final ModuleDescriptor DESCRIPTOR = ModuleDescriptor.builder(ID, "Streamer Mode", "Keep your name, server and location off stream")
			.keywords("streamer", "stream", "record", "recording", "obs", "twitch", "youtube", "privacy", "hide ip", "nick").icon(IconId.GAUGE)
			.category(Category.UTILITY)
			.section("Privacy", HIDE_NAME, SHOWN_NAME, HIDE_SERVER, MASK_CHAT, HIDE_COORDS)
			.section("Pop-ups", HIDE_FRIENDS)
			.note("Only your screen changes: the server and other players still see your real name. Set a Toggle mod key to switch it "
				+ "in a second when you go live. Chat lines are hidden as they arrive while it's on.")
			.build();

		private StreamerMode() {
		}

		/** Why {@code setting} changes nothing as the module is set now, or null. Allocation-free. */
		public static @Nullable String inactiveReason(ModuleState module, SettingDescriptor<?> setting) {
			if (setting == SHOWN_NAME) {
				return module.bool(HIDE_NAME) ? null : "Turn on Hide your name first";
			}
			return null;
		}
	}
}

package com.flintclient.client.module.social;

import com.flintclient.client.control.feature.CosmeticKinds;
import com.flintclient.client.module.account.LauncherLink;
import com.flintclient.client.module.account.LauncherLink.LinkException;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Friends and the Flint Store for the game, through the game link to the Flint app that started it ({@link LauncherLink},
 * the launcher's {@code social/game.rs} and {@code store/game.rs}): the Friends page's state and actions, the account's Store
 * items, wearing one, and an item's picture. The sessions stay the launcher's: the game sends only what it plays as
 * ({@code playing}) and what the player did.
 *
 * <p>Answers are untrusted: every field is checked here (UUIDs are 32 hex digits, statuses one of the known ones, text cut
 * short and without control characters, lists capped) and anything malformed is left out. Calls block: run them off the
 * render thread. Platform-free (Gson and sockets).
 */
public final class SocialLink implements FriendsClient.Source {
	/** A list or a poll: Flint answers from memory. */
	private static final int QUICK_MILLIS = 6000;
	/** The longest Flint holds a poll (it allows 25 s). */
	static final int MAX_WAIT_MILLIS = 25_000;
	/** An action may sign in first (the launcher allows 45 s). */
	private static final int ACTION_MILLIS = 50_000;
	/** The Store: an inventory, or an equip and the inventory after it (the launcher allows 40 s). */
	private static final int STORE_MILLIS = 45_000;
	/** 300 friends, 200 requests and a chat's 50 messages of up to 1,000 characters fit with room to spare. */
	private static final int MAX_FRIENDS_REPLY = 512 * 1024;
	/**
	 * The Store's lists (cosmetics, equip, emotes, storeCatalog, storeHome, creator): every animated cape's manifest names all
	 * its strips (the production catalog's 22 take about 270 KB), and the launcher sends them all (store/game.rs, 1.0.5).
	 */
	static final int MAX_STORE_REPLY = 4 * 1024 * 1024;
	/** An item's picture: a PNG of up to 1 MiB as base64. */
	private static final int MAX_ART_REPLY = 1_500_000;
	static final int MAX_ART_BYTES = 1024 * 1024;
	static final int MAX_FRIENDS = 300;
	static final int MAX_REQUESTS = 100;
	static final int MAX_MESSAGES = 200;
	static final int MAX_PLAYERS = 50;
	static final int MAX_ITEMS = 500;
	public static final int MAX_BODY = 1000;
	static final int MAX_NAME = 32;

	/** The statuses a friend shows, and the ones the player can pick. */
	public static final List<String> FRIEND_STATUSES = List.of("online", "busy", "away", "offline");
	public static final List<String> MY_STATUSES = List.of("online", "busy", "away", "invisible");
	/** The slots the Store knows ({@link CosmeticKinds#SLOTS}). */
	public static final List<String> SLOTS = CosmeticKinds.SLOTS;
	/** The skin changer's list at most (the launcher keeps 60). */
	static final int MAX_SKINS = 100;
	/** A skin's picture: a 64 KiB PNG as base64, with room. */
	private static final int MAX_SKIN_REPLY = 128 * 1024;
	/** Adding a skin looks it up at Mojang and downloads it; applying signs in and uploads (the launcher allows 40 s). */
	private static final int SKIN_MILLIS = 45_000;

	private final LauncherLink link;

	public SocialLink(LauncherLink link) {
		this.link = link;
	}

	/** This game's link, or null when Flint didn't start it. */
	public static @Nullable SocialLink get() {
		LauncherLink link = LauncherLink.get();
		return link == null ? null : new SocialLink(link);
	}

	// ---------- what comes back ----------

	/**
	 * The player as Friends sees them. {@code lastSeen} (who sees when they were last on: friends or nobody) and {@code gifts} (who
	 * may send them gifts: everyone, friends or nobody) are null from a Friends service that doesn't have them yet: the settings
	 * then don't offer them.
	 */
	public record Me(String uuid, String name, String status, boolean allowRequests, @Nullable String lastSeen, @Nullable String gifts) {
		public Me(String uuid, String name, String status, boolean allowRequests) {
			this(uuid, name, status, allowRequests, null, null);
		}
	}

	/** Who may see when the player was last on, and who may send them gifts (the Friends service's privacy settings). */
	public static final List<String> LAST_SEEN = List.of("friends", "nobody");
	public static final List<String> GIFTS = List.of("everyone", "friends", "nobody");

	/**
	 * {@code last}: the newest message Flint has with them (for the list's preview), or null (none known, or an app before
	 * 1.0.9).
	 */
	public record Friend(String uuid, String name, String status, boolean inGame, long lastSeen, boolean pinned, int unread, @Nullable Last last) {
		public Friend(String uuid, String name, String status, boolean inGame, long lastSeen, boolean pinned, int unread) {
			this(uuid, name, status, inGame, lastSeen, pinned, unread, null);
		}

		public boolean online() {
			return !"offline".equals(status);
		}
	}

	/** A friend request; {@code id} goes back to Flint exactly as it came (a number or a short string). */
	public record Request(JsonPrimitive id, String uuid, String name, long at) {
		public String key() {
			return id.getAsString();
		}
	}

	/** {@code attachment}: its file (1.0.9; the body may then be empty), or null. */
	public record Message(long id, String from, String to, String body, boolean sensitive, long at, boolean read, @Nullable Attachment attachment) {
		public Message(long id, String from, String to, String body, boolean sensitive, long at, boolean read) {
			this(id, from, to, body, sensitive, at, read, null);
		}
	}

	/**
	 * A message's file as the server describes it (chat-attachments-api.md, ATT). {@code kind}: image, video, text, schematic or
	 * resource_pack; {@code type} its MIME type; {@code width}/{@code height} 0 when unknown; {@code deleted}: the file is gone
	 * ("File no longer available").
	 */
	public record Attachment(String id, String name, String kind, String type, long size, int width, int height, boolean deleted) {
		public static final List<String> KINDS = List.of("image", "video", "text", "schematic", "resource_pack");

		public boolean image() {
			return "image".equals(kind);
		}

		public boolean pack() {
			return "resource_pack".equals(kind);
		}

		/** A .zip by its name (every resource pack is one): the warning line shows under it. */
		public boolean zip() {
			return pack() || name.toLowerCase(Locale.ROOT).endsWith(".zip");
		}
	}

	/** A conversation's newest message for the list: its first characters (empty when private) and its file's kind, or null. */
	public record Last(long id, boolean mine, String body, boolean sensitive, @Nullable String attachment, long at) {
	}

	/**
	 * A file on its way (the app's and the games'), or one that ended in the last 10 s. {@code state}: uploading, sending, failed
	 * or done; {@code error} a code when failed (too_large, blocked_type, rate_limited, not_friends, storage_error, unavailable,
	 * cancelled, offline…); {@code messageId} the sent message's id when done (else -1).
	 */
	public record Upload(String clientId, String to, String name, long size, long sent, String state, @Nullable String error, long messageId) {
		public static final List<String> STATES = List.of("uploading", "sending", "failed", "done");

		public float progress() {
			return size <= 0 ? 0 : Math.max(0, Math.min(1, sent / (float) size));
		}

		public boolean running() {
			return "uploading".equals(state) || "sending".equals(state);
		}
	}

	/** A message's file on this computer, as Flint fetched it (a WebP comes as a PNG). */
	public record LocalFile(String path, String type, String name, long size) {
	}

	/** What Flint answered to {@code attach}: the file was checked and is on its way. */
	public record Started(String name, long size, String kind) {
	}

	/** The chat the game has open: the latest messages (oldest first); {@code more}: Flint has older ones. */
	public record Chat(String with, List<Message> messages, boolean loaded, boolean more) {
	}

	/**
	 * The Friends page's state. {@code phase}: signed_out, connecting, unavailable, ready or error; {@code error} a short
	 * code then (or when a ready state couldn't be refreshed); {@code offline}: the last sync found no network. {@code typing}:
	 * the friends typing to the player now (their uuids; the app keeps each for 5 s after their last keystroke). {@code groups}:
	 * the group chats ({@link GroupsLink}); null while the server has groups off or the app is older (no group shows then).
	 * {@code invitesRev}: the live invite signal, bumped by the app when the invite rewards change (-1: an app without it);
	 * {@code invites}: its summary (the count and tiers) when the app sends one.
	 */
	public record Friends(boolean configured, String phase, boolean testIdentity, @Nullable Me me, List<Friend> friends, List<Request> incoming,
		List<Request> outgoing, boolean offline, boolean stale, @Nullable String error, @Nullable Chat chat, List<String> typing, List<Upload> uploads,
		GroupsLink.@Nullable Groups groups, long invitesRev, GroupsLink.@Nullable InviteSummary invites) {
		/** Without the live invite signal ({@code invitesRev} -1, no summary: an app that doesn't send it). */
		public Friends(boolean configured, String phase, boolean testIdentity, @Nullable Me me, List<Friend> friends, List<Request> incoming,
			List<Request> outgoing, boolean offline, boolean stale, @Nullable String error, @Nullable Chat chat, List<String> typing, List<Upload> uploads,
			GroupsLink.@Nullable Groups groups) {
			this(configured, phase, testIdentity, me, friends, incoming, outgoing, offline, stale, error, chat, typing, uploads, groups, -1, null);
		}

		public Friends(boolean configured, String phase, boolean testIdentity, @Nullable Me me, List<Friend> friends, List<Request> incoming,
			List<Request> outgoing, boolean offline, boolean stale, @Nullable String error, @Nullable Chat chat, List<String> typing, List<Upload> uploads) {
			this(configured, phase, testIdentity, me, friends, incoming, outgoing, offline, stale, error, chat, typing, uploads, null, -1, null);
		}

		public Friends(boolean configured, String phase, boolean testIdentity, @Nullable Me me, List<Friend> friends, List<Request> incoming,
			List<Request> outgoing, boolean offline, boolean stale, @Nullable String error, @Nullable Chat chat, List<String> typing) {
			this(configured, phase, testIdentity, me, friends, incoming, outgoing, offline, stale, error, chat, typing, List.of(), null, -1, null);
		}

		public boolean ready() {
			return "ready".equals(phase);
		}

		/** What the Friends button counts: requests waiting and unread messages (a muted group's not). */
		public int badge() {
			if (!ready() && !stale) {
				return 0;
			}
			int count = incoming.size();
			for (Friend friend : friends) {
				count += friend.unread();
			}
			return count + (groups == null ? 0 : groups.badge());
		}

		public @Nullable Friend friend(String uuid) {
			for (Friend friend : friends) {
				if (friend.uuid().equals(uuid)) {
					return friend;
				}
			}
			return null;
		}
	}

	/** A player found by name. {@code relation}: none, friend, incoming, outgoing or self. */
	public record Player(String uuid, String name, String relation, boolean accepts) {
	}

	/** A page of older messages; {@code complete}: there are none before it. */
	public record Page(List<Message> messages, boolean complete) {
	}

	/** A Friends state and Flint's revision of it (-1: a Flint that can't hold a request until it changes). */
	public record Held(Friends friends, long revision) {
	}

	/** The small capitals Unicode has (ᴀ ʙ ᴄ …), each with its plain letter at the same index of {@link #SMALL_CAPS_TO}. */
	private static final String SMALL_CAPS = "\u1D00\u0299\u1D04\u1D05\u1D07\uA730\u0262\u029C\u026A\u1D0A\u1D0B\u029F\u1D0D\u0274\u1D0F\u1D18\u01EB\u0280\uA731\u1D1B\u1D1C\u1D20\u1D21\u028F\u1D22";
	private static final String SMALL_CAPS_TO = "abcdefghijklmnopqrstuvwyz";

	/**
	 * A Store name in plain letters (audit F14: "ᴍᴏᴏɴ ᴅʀᴀɢᴏɴ ʀɪɴɢᴛᴀɪʟ" drew as a row of tiny broken glyphs): compatibility forms
	 * (maths bold, full width, circled) as their letters, small capitals as letters in title case. Plain names, accents and
	 * other scripts stay as they are. Pure.
	 */
	public static String plainName(String name) {
		if (name == null) {
			return null;
		}
		boolean plain = true;
		for (int i = 0; i < name.length() && plain; i++) {
			plain = name.charAt(i) < 0x7F;
		}
		if (plain) {
			return name;
		}
		String n = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFKC);
		StringBuilder out = new StringBuilder(n.length());
		boolean caps = false;
		for (int i = 0; i < n.length(); i++) {
			char ch = n.charAt(i);
			int at = SMALL_CAPS.indexOf(ch);
			if (at >= 0) {
				caps = true;
				out.append(SMALL_CAPS_TO.charAt(at));
			} else {
				out.append(ch);
			}
		}
		if (!caps) {
			return out.toString();
		}
		// Small capitals were the name's capitals: each word starts with one.
		boolean start = true;
		for (int i = 0; i < out.length(); i++) {
			char ch = out.charAt(i);
			if (Character.isLetter(ch)) {
				out.setCharAt(i, start ? Character.toUpperCase(ch) : Character.toLowerCase(ch));
				start = false;
			} else {
				start = Character.isWhitespace(ch) || ch == '-' || ch == '(';
			}
		}
		return out.toString();
	}

	/**
	 * One Store item the account owns; {@code art}: its picture's version, or -1 when it has none; {@code animation}: an
	 * animated cape's manifest as the Store wrote it (read with {@code CapeAnimation.parse}), or null for a still one (and from
	 * a Flint app before 1.0.3).
	 */
	/**
	 * {@code unlock}: how an item the account doesn't own unlocks when it is a community reward (the Flint app passes the
	 * community catalog's {@code requirement.type}: {@code discord_member}, {@code discord_booster}, {@code first_launch}…);
	 * null for one for sale.
	 */
	/**
	 * {@code priceMinor} and {@code currency}: a locked item's real-money price in the Store's catalog (minor units of the ISO
	 * 4217 {@code currency}: 499 USD is $4.99), or -1 and null when the Store sells it for no money (and from a Flint app before
	 * 1.0.5); {@code price} is its Merit price (-1: none).
	 */
	public record Item(String id, String name, String kind, boolean gift, @Nullable String giftFrom, boolean test, long art,
		@Nullable JsonObject animation, boolean owned, long price, long addedAt, @Nullable JsonObject model, @Nullable String unlock,
		@Nullable String slug, long priceMinor, @Nullable String currency) {
		public Item {
			// Fancy letters (small capitals, maths bold, full width) read as plain words in the Font setting (audit F14).
			name = plainName(name);
		}

		public Item(String id, String name, String kind, boolean gift, @Nullable String giftFrom, boolean test, long art,
			@Nullable JsonObject animation, boolean owned, long price, long addedAt, @Nullable JsonObject model, @Nullable String unlock,
			@Nullable String slug) {
			this(id, name, kind, gift, giftFrom, test, art, animation, owned, price, addedAt, model, unlock, slug, -1, null);
		}

		public Item(String id, String name, String kind, boolean gift, @Nullable String giftFrom, boolean test, long art,
			@Nullable JsonObject animation, boolean owned, long price, long addedAt, @Nullable JsonObject model, @Nullable String unlock) {
			this(id, name, kind, gift, giftFrom, test, art, animation, owned, price, addedAt, model, unlock, null);
		}

		public Item(String id, String name, String kind, boolean gift, @Nullable String giftFrom, boolean test, long art,
			@Nullable JsonObject animation, boolean owned, long price, long addedAt, @Nullable JsonObject model) {
			this(id, name, kind, gift, giftFrom, test, art, animation, owned, price, addedAt, model, null);
		}

		public Item(String id, String name, String kind, boolean gift, @Nullable String giftFrom, boolean test, long art) {
			this(id, name, kind, gift, giftFrom, test, art, null);
		}

		public Item(String id, String name, String kind, boolean gift, @Nullable String giftFrom, boolean test, long art,
			@Nullable JsonObject animation) {
			this(id, name, kind, gift, giftFrom, test, art, animation, true, -1, 0, null);
		}

		/** The slot it is worn in (null: an emote, or a kind this game doesn't know). */
		public @Nullable String slot() {
			return CosmeticKinds.slotOf(kind);
		}
	}

	/**
	 * One skin in the skin changer's list (the launcher's {@code skin_library.rs}): {@code id} its PNG's SHA-256, {@code variant}
	 * the arm model it suggests ({@code classic} or {@code slim}), {@code legacy} a 64×32 skin.
	 */
	public record Skin(String id, String name, String source, String origin, String variant, boolean legacy, long addedAt) {
	}

	/**
	 * {@code version}: the Store's inventory version this list is (it only grows: a list of a lower version than one shown is
	 * older), or -1 from a Flint app that doesn't say.
	 */
	public record Cosmetics(String storeUrl, List<Item> items, Map<String, String> equipped, boolean stale, @Nullable String problem,
		long version, List<Item> shop, @Nullable List<String> emotes) {
		public Cosmetics(String storeUrl, List<Item> items, Map<String, String> equipped, boolean stale, @Nullable String problem, long version) {
			this(storeUrl, items, equipped, stale, problem, version, List.of(), null);
		}

		public @Nullable String worn(String slot) {
			return equipped.get(slot);
		}
	}

	/**
	 * The account's badges as the Flint app has them (the website's {@code /me}): {@code badges} the marks it owns by name
	 * ("default" first), {@code badge} the one other players see. Both null when the app or the Store has no list (then the
	 * game works its marks out itself).
	 */
	public record Badges(@Nullable List<String> badges, @Nullable String badge) {
	}
	// ---------- Friends ----------

	/** The Friends page's state for the account the game plays as ({@code playing}), with the chat it has open. */
	@Override
	public Friends friends(String playing, @Nullable String chat) throws LinkException {
		return friends(playing, chat, -1, 0, null).friends();
	}

	/**
	 * {@link #friends(String, String)}, which Flint holds until its state is no longer revision {@code since} (a pushed
	 * message, a request, a sync), for at most {@code waitMillis}, so the game hears of a change at once. {@code since} -1:
	 * answered at once. {@code call} cuts it short. A Flint from before 1.0.4 answers at once with no revision (-1).
	 */
	@Override
	public Held friends(String playing, @Nullable String chat, long since, int waitMillis, LauncherLink.@Nullable Call call) throws LinkException {
		JsonObject fields = new JsonObject();
		fields.addProperty("playing", playing);
		if (chat != null) {
			fields.addProperty("chat", chat);
		}
		int wait = since >= 0 ? Math.max(0, Math.min(MAX_WAIT_MILLIS, waitMillis)) : 0;
		if (wait > 0) {
			fields.addProperty("since", since);
			fields.addProperty("waitMs", wait);
		}
		JsonObject reply = link.request("friends", fields, QUICK_MILLIS + wait, MAX_FRIENDS_REPLY, call);
		return new Held(readFriends(reply, chat), revision(reply));
	}

	/** Flint's state revision in an answer; -1 when there is none (a Flint that can't hold a request). */
	public static long revision(JsonObject reply) {
		JsonElement value = reply.get("revision");
		if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
			return -1;
		}
		try {
			return Math.max(-1, value.getAsJsonPrimitive().getAsBigDecimal().longValueExact());
		} catch (ArithmeticException | NumberFormatException e) {
			return -1;
		}
	}

	/** Runs one of the page's actions ({@code {"kind": "send", …}}) and returns Flint's answer. */
	public JsonObject act(String playing, JsonObject action) throws LinkException {
		JsonObject fields = new JsonObject();
		fields.addProperty("playing", playing);
		fields.add("action", action);
		return link.request("friendsAction", fields, ACTION_MILLIS, MAX_FRIENDS_REPLY);
	}

	public static JsonObject action(String kind) {
		JsonObject action = new JsonObject();
		action.addProperty("kind", kind);
		return action;
	}

	/** Sends a friend request: "sent", or "accepted" when they had already asked. */
	public String request(String playing, String name) throws LinkException {
		JsonObject action = action("request");
		action.addProperty("name", name);
		String result = string(act(playing, action), "result");
		return "accepted".equals(result) ? "accepted" : "sent";
	}

	public void respond(String playing, Request request, boolean accept) throws LinkException {
		JsonObject action = action("respond");
		action.add("id", request.id());
		action.addProperty("accept", accept);
		act(playing, action);
	}

	public void cancel(String playing, Request request) throws LinkException {
		JsonObject action = action("cancel");
		action.add("id", request.id());
		act(playing, action);
	}

	public void remove(String playing, String friend) throws LinkException {
		JsonObject action = action("remove");
		action.addProperty("uuid", friend);
		act(playing, action);
	}

	public void pin(String playing, String friend, boolean pinned) throws LinkException {
		JsonObject action = action("pin");
		action.addProperty("uuid", friend);
		action.addProperty("pinned", pinned);
		act(playing, action);
	}

	/** Sends a message; {@code clientId} (a UUID, the same on every retry) keeps a retry from storing it twice. */
	public Message send(String playing, String to, String body, boolean sensitive, String clientId) throws LinkException {
		JsonObject action = action("send");
		action.addProperty("to", to);
		action.addProperty("body", body);
		action.addProperty("sensitive", sensitive);
		action.addProperty("clientId", clientId);
		JsonElement message = act(playing, action).get("message");
		Message sent = message != null && message.isJsonObject() ? readMessage(message.getAsJsonObject()) : null;
		if (sent == null) {
			throw new LinkException("invalid", false);
		}
		return sent;
	}

	/** Older messages with {@code friend}, before message {@code before} (0: the latest page). */
	public Page history(String playing, String friend, long before) throws LinkException {
		JsonObject action = action("history");
		action.addProperty("with", friend);
		if (before > 0) {
			action.addProperty("before", before);
		}
		JsonObject reply = act(playing, action);
		List<Message> messages = new ArrayList<>();
		for (JsonObject entry : objects(reply, "messages", MAX_MESSAGES)) {
			Message message = readMessage(entry);
			if (message != null && (message.from().equals(friend) || message.to().equals(friend))) {
				messages.add(message);
			}
		}
		messages.sort((a, b) -> Long.compare(a.id(), b.id()));
		return new Page(List.copyOf(messages), bool(reply, "complete"));
	}

	// ---------- files (1.0.9: the app's social/attachments.rs through game.rs; the game never calls the server itself) ----------

	/**
	 * Sends the file at {@code path} (absolute) to {@code to}: Flint checks it at once (a refusal throws with its code:
	 * too_large, blocked_type, unreadable…), then uploads and sends it in the background ({@link Friends#uploads()}).
	 * {@code clientId}: the game's id for it (a UUID), the same on a retry.
	 */
	public Started attach(String playing, String to, String path, String body, boolean sensitive, String clientId) throws LinkException {
		JsonObject action = action("attach");
		action.addProperty("to", to);
		action.addProperty("path", path);
		action.addProperty("body", body);
		action.addProperty("sensitive", sensitive);
		action.addProperty("clientId", clientId);
		JsonObject reply = act(playing, action);
		String name = fileName(string(reply, "name"));
		String kind = string(reply, "kind");
		return new Started(name == null ? "file" : name, Math.max(0, number(reply, "size")), kind != null && Attachment.KINDS.contains(kind) ? kind : "");
	}

	/** Stops a file on its way (nothing when there is none: the capability probe uses that). */
	public void cancelUpload(String playing, String clientId) throws LinkException {
		JsonObject action = action("cancelUpload");
		action.addProperty("clientId", clientId);
		act(playing, action);
	}

	/** A message's file on this computer (Flint downloads it first if needed). */
	public LocalFile attachmentFile(String playing, String id) throws LinkException {
		JsonObject action = action("attachment");
		action.addProperty("id", id);
		JsonObject reply = act(playing, action);
		String path = string(reply, "path");
		if (path == null || path.isEmpty() || path.length() > 4096) {
			throw new LinkException("invalid", false);
		}
		String type = string(reply, "type");
		String name = fileName(string(reply, "name"));
		return new LocalFile(path, type == null ? "application/octet-stream" : type.toLowerCase(Locale.ROOT), name == null ? "file" : name,
			Math.max(0, number(reply, "size")));
	}

	/** Saves a message's file into the player's Downloads folder (Flint shows it in the file manager); where it went. */
	public String saveAttachment(String playing, String id) throws LinkException {
		JsonObject action = action("saveAttachment");
		action.addProperty("id", id);
		String path = string(act(playing, action), "path");
		if (path == null || path.isEmpty() || path.length() > 4096) {
			throw new LinkException("invalid", false);
		}
		return path;
	}

	public void read(String playing, String friend, long upTo) throws LinkException {
		JsonObject action = action("read");
		action.addProperty("with", friend);
		action.addProperty("upTo", upTo);
		act(playing, action);
	}

	/** Changes the player's status ({@link #MY_STATUSES}) and/or whether they take requests; null leaves one as it is. */
	public @Nullable Me settings(String playing, @Nullable String status, @Nullable Boolean allowRequests) throws LinkException {
		return settings(playing, status, allowRequests, null, null);
	}

	/**
	 * As above, with who sees when the player was last on ({@link #LAST_SEEN}) and who may send them gifts ({@link #GIFTS}): send
	 * those two only when the player's {@link Me} has them (a Friends service without them refuses the whole change).
	 */
	public @Nullable Me settings(String playing, @Nullable String status, @Nullable Boolean allowRequests, @Nullable String lastSeen,
		@Nullable String gifts) throws LinkException {
		JsonObject action = action("settings");
		if (lastSeen != null) {
			action.addProperty("lastSeen", lastSeen);
		}
		if (gifts != null) {
			action.addProperty("gifts", gifts);
		}
		if (status != null) {
			action.addProperty("status", status);
		}
		if (allowRequests != null) {
			action.addProperty("allowRequests", allowRequests);
		}
		JsonElement me = act(playing, action).get("me");
		return me != null && me.isJsonObject() ? readMe(me.getAsJsonObject()) : null;
	}

	public List<Player> search(String playing, String query) throws LinkException {
		JsonObject action = action("search");
		action.addProperty("query", query);
		List<Player> players = new ArrayList<>();
		for (JsonObject entry : objects(act(playing, action), "players", MAX_PLAYERS)) {
			String uuid = uuid(entry, "uuid");
			String name = name(entry, "name");
			if (uuid != null && name != null) {
				players.add(new Player(uuid, name, oneOf(entry, "relation", List.of("none", "friend", "incoming", "outgoing", "self"), "none"),
					bool(entry, "accepts")));
			}
		}
		return List.copyOf(players);
	}

	/** Retry: Flint signs in now if needed, then syncs. */
	public void connect(String playing) throws LinkException {
		act(playing, action("connect"));
	}

	// ---------- the Flint Store ----------

	/** The account's Store items and what it wears; an error (to show as it is) when it isn't signed in to the Store. */
	public Cosmetics cosmetics(String playing) throws LinkException {
		JsonObject fields = new JsonObject();
		fields.addProperty("playing", playing);
		return readCosmetics(link.request("cosmetics", fields, STORE_MILLIS, MAX_STORE_REPLY));
	}

	// ---------- the in-game Flint Store (gamelink ops wallet, storeCatalog, storeHome, creators, creator, storeArt, storeBuy,
	// giftLink); each answers an error while the Flint app has no such op, and the Store screen shows what it can without it ----------

	/** A Store creator: handle, name, accent (0: none), bio, social link labels, item count, avatar and banner art ids, item ids. */
	public record Creator(String handle, String name, int accent, String bio, List<String> links, long items, @Nullable String avatar,
		@Nullable String banner, List<String> preview) {
	}

	/** One creator's storefront: the creator and its items (the Store's, owned ones included), newest first. */
	public record Storefront(Creator creator, List<Item> items) {
	}

	/** The Store's home: its banners (turning every {@code rotateMillis}), its featured items' ids, its collections. */
	public record StoreHome(List<Banner> banners, List<String> featured, List<Collection> collections, long rotateMillis) {
	}

	/** A home banner: its art (16:9) and what a click opens: a collection (its slug), an item (its id), or a Store page. */
	public record Banner(String title, String art, @Nullable String collection, @Nullable String item, @Nullable String url) {
	}

	/** A Store collection: slug, title, its items' ids. */
	public record Collection(String slug, String title, List<String> ids) {
	}

	/** The Store's catalog: every listed item, which of them the account owns, its collections. */
	public record Catalog(List<Item> items, java.util.Set<String> owned, List<Collection> collections, Map<String, JsonObject> featuredArt) {
		public Catalog(List<Item> items, java.util.Set<String> owned, List<Collection> collections) {
			this(items, owned, collections, Map.of());
		}
	}

	/** A Merit purchase's answer: the balance after it. */
	public record Bought(long balance) {
	}

	/** The account's Merit balance (as the Flint app shows it). */
	public long wallet(String playing) throws LinkException {
		JsonObject fields = new JsonObject();
		fields.addProperty("playing", playing);
		JsonObject reply = link.request("wallet", fields, STORE_MILLIS, MAX_FRIENDS_REPLY);
		return Math.max(0, number(reply, "merits"));
	}

	/** Every item the Store lists, owned ones marked. */
	public Catalog storeCatalog(String playing) throws LinkException {
		JsonObject fields = new JsonObject();
		fields.addProperty("playing", playing);
		JsonObject reply = link.request("storeCatalog", fields, STORE_MILLIS, MAX_STORE_REPLY);
		java.util.Set<String> owned = new java.util.HashSet<>();
		for (JsonObject entry : objects(reply, "items", MAX_ITEMS)) {
			String id = cosmeticId(string(entry, "id"));
			if (id != null && bool(entry, "owned")) {
				owned.add(id);
			}
		}
		// Each collection's items: as the answer lists them, and as each item says it belongs.
		List<Item> items = readItems(reply, "items", false);
		Map<String, List<String>> members = new LinkedHashMap<>();
		for (JsonObject entry : objects(reply, "items", MAX_ITEMS)) {
			String id = cosmeticId(string(entry, "id"));
			JsonElement in = entry.get("collections");
			if (id != null && in != null && in.isJsonArray()) {
				for (JsonElement slug : in.getAsJsonArray()) {
					if (slug != null && slug.isJsonPrimitive() && slug.getAsJsonPrimitive().isString() && slug.getAsString().matches("[a-z0-9][a-z0-9-]{0,79}")) {
						members.computeIfAbsent(slug.getAsString(), k -> new ArrayList<>()).add(id);
					}
				}
			}
		}
		// Each item's Featured card picture (the Flint app checked it; the game checks its addresses and files again).
		Map<String, JsonObject> art = new LinkedHashMap<>();
		for (JsonObject entry : objects(reply, "items", MAX_ITEMS)) {
			String id = cosmeticId(string(entry, "id"));
			JsonElement featuredArt = entry.get("featuredArt");
			if (id != null && featuredArt != null && featuredArt.isJsonObject() && art.size() < 60) {
				art.put(id, featuredArt.getAsJsonObject());
			}
		}
		return new Catalog(items, java.util.Set.copyOf(owned), readCollections(reply, members), Map.copyOf(art));
	}

	private static List<Collection> readCollections(JsonObject reply, Map<String, List<String>> members) {
		List<Collection> out = new ArrayList<>();
		for (JsonObject entry : objects(reply, "collections", 60)) {
			String slug = string(entry, "slug");
			String title = string(entry, "title");
			if (slug == null || !slug.matches("[a-z0-9][a-z0-9-]{0,79}") || title == null || title.isBlank()) {
				continue;
			}
			List<String> ids = new ArrayList<>(ids(entry, "ids", 400));
			for (String id : members.getOrDefault(slug, List.of())) {
				if (!ids.contains(id)) {
					ids.add(id);
				}
			}
			out.add(new Collection(slug, clean(title, 60, false), List.copyOf(ids)));
		}
		return List.copyOf(out);
	}

	/** The Store's home page: banners and featured items. */
	public StoreHome storeHome() throws LinkException {
		JsonObject reply = link.request("storeHome", new JsonObject(), STORE_MILLIS, MAX_STORE_REPLY);
		List<Banner> banners = new ArrayList<>();
		for (JsonObject entry : objects(reply, "banners", 8)) {
			String art = string(entry, "art");
			String title = string(entry, "title");
			String collection = string(entry, "collection");
			String url = string(entry, "linkUrl");
			if (art != null && art.matches("[A-Za-z0-9._:-]{1,120}")) {
				banners.add(new Banner(title == null ? "" : clean(title, 80, false), art,
					collection != null && collection.matches("[a-z0-9][a-z0-9-]{0,79}") ? collection : null, cosmeticId(string(entry, "linkCosmeticId")),
					url != null && url.matches("https://[A-Za-z0-9.-]{1,120}(:[0-9]{1,5})?/[^\s]{0,400}") ? url : null));
			}
		}
		long rotate = number(reply, "rotateMs");
		return new StoreHome(List.copyOf(banners), ids(reply, "featured", 24), readCollections(reply, Map.of()),
			rotate >= 2000 && rotate <= 120_000 ? rotate : 7000);
	}

	/** The Store's partners: {@code available} false while the Store has none to show yet (its route isn't there). */
	public record Partners(boolean available, List<Creator> list) {
	}

	/** The Flint Store's creators (its partners). */
	public Partners creators() throws LinkException {
		JsonObject reply = link.request("creators", new JsonObject(), STORE_MILLIS, MAX_FRIENDS_REPLY);
		List<Creator> list = new ArrayList<>();
		for (JsonObject entry : objects(reply, "creators", 200)) {
			Creator c = readCreator(entry);
			if (c != null) {
				list.add(c);
			}
		}
		JsonElement available = reply.get("available");
		return new Partners(available == null || !available.isJsonPrimitive() || available.getAsBoolean(), List.copyOf(list));
	}

	/** One creator's storefront ({@code handle} as the creators list gave it). */
	public Storefront creator(String handle, @Nullable String playing) throws LinkException {
		JsonObject fields = new JsonObject();
		fields.addProperty("handle", handle);
		if (playing != null) {
			fields.addProperty("playing", playing);
		}
		JsonObject reply = link.request("creator", fields, STORE_MILLIS, MAX_STORE_REPLY);
		JsonElement one = reply.get("creator");
		Creator c = one != null && one.isJsonObject() ? readCreator(one.getAsJsonObject()) : null;
		if (c == null) {
			throw new LinkException("invalid", false);
		}
		return new Storefront(c, readItems(reply, "items", false));
	}

	/** A Store picture: its type ("png" or "jpeg") and bytes. */
	public record StoreArt(String type, byte[] bytes) {
	}

	/** A Store picture (a creator's avatar or banner, a home banner), fetched and checked by the Flint app. */
	public StoreArt storeArt(String id) throws LinkException {
		JsonObject fields = new JsonObject();
		fields.addProperty("id", id);
		// A PNG comes twice in the reply ({png} and {type, data}, as the Flint app sends it): room for both copies.
		JsonObject reply = link.request("storeArt", fields, STORE_MILLIS, 2 * (MAX_ART_BYTES * 4 / 3) + 1024);
		String type = string(reply, "type");
		String data = string(reply, "data");
		if (data == null) {
			data = string(reply, "png");
			type = "png";
		}
		if (data == null || data.length() > MAX_ART_BYTES * 4 / 3 + 8 || type == null || !type.matches("png|jpeg|jpg")) {
			throw new LinkException("Flint sent a picture this game can't read.", false);
		}
		try {
			return new StoreArt("jpg".equals(type) ? "jpeg" : type, Base64.getDecoder().decode(data));
		} catch (IllegalArgumentException e) {
			throw new LinkException("Flint sent a picture this game can't read.", false);
		}
	}

	/** Buys {@code id} with Merit at {@code expectedPrice}; the Store's refusal (insufficient_coins, price_changed, ...) is thrown. */
	public Bought storeBuy(String playing, String id, long expectedPrice) throws LinkException {
		JsonObject fields = new JsonObject();
		fields.addProperty("playing", playing);
		fields.addProperty("id", id);
		fields.addProperty("expectedPrice", expectedPrice);
		JsonObject reply = link.request("storeBuy", fields, STORE_MILLIS, MAX_FRIENDS_REPLY);
		return new Bought(Math.max(0, number(reply, "balance")));
	}

	/** The Store's gift page for {@code id} to {@code to} (a friend's Minecraft UUID; null: the page asks whom it is for). */
	public String giftLink(String id, @Nullable String to) throws LinkException {
		JsonObject fields = new JsonObject();
		fields.addProperty("id", id);
		if (to != null) {
			fields.addProperty("to", to);
		}
		JsonObject reply = link.request("giftLink", fields, STORE_MILLIS, MAX_FRIENDS_REPLY);
		String url = string(reply, "url");
		if (url == null || !url.matches("https://[A-Za-z0-9.-]{1,120}(:[0-9]{1,5})?/[^\\s]{0,400}")) {
			throw new LinkException("invalid", false);
		}
		return url;
	}

	static @Nullable Creator readCreator(JsonObject entry) {
		String handle = string(entry, "handle");
		if (handle == null || !handle.matches("[A-Za-z0-9_.-]{1,40}")) {
			return null;
		}
		String name = string(entry, "name");
		String accent = string(entry, "accent");
		int rgb = accent != null && accent.matches("#[0-9A-Fa-f]{6}") ? 0xFF000000 | Integer.parseInt(accent.substring(1), 16) : 0;
		String bio = string(entry, "bio");
		List<String> links = new ArrayList<>();
		for (JsonObject l : objects(entry, "links", 6)) {
			String label = string(l, "label");
			if (label != null && !label.isBlank()) {
				links.add(clean(label, 40, false));
			}
		}
		String avatar = string(entry, "avatar");
		String banner = string(entry, "banner");
		long count = entry.has("itemCount") ? number(entry, "itemCount") : number(entry, "items");
		List<String> preview = ids(entry, "previewIds", 10);
		return new Creator(handle, clean(name != null ? name : handle, 60, false), rgb, bio == null ? "" : clean(bio, 300, false),
			List.copyOf(links), Math.max(0, count), avatar != null && avatar.matches("[A-Za-z0-9._:-]{1,120}") ? avatar : null,
			banner != null && banner.matches("[A-Za-z0-9._:-]{1,120}") ? banner : null, preview.isEmpty() ? ids(entry, "preview", 10) : preview);
	}

	private static List<String> ids(JsonObject object, String key, int max) {
		List<String> out = new ArrayList<>();
		JsonElement list = object.get(key);
		if (list != null && list.isJsonArray()) {
			for (JsonElement e : list.getAsJsonArray()) {
				String id = e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? cosmeticId(e.getAsString()) : null;
				if (id != null && out.size() < max && !out.contains(id)) {
					out.add(id);
				}
			}
		}
		return List.copyOf(out);
	}

	/** Wears {@code id} in {@code slot} (null: empties it); the items after it. */
	public Cosmetics equip(String playing, String slot, @Nullable String id) throws LinkException {
		JsonObject fields = new JsonObject();
		fields.addProperty("playing", playing);
		fields.addProperty("slot", slot);
		if (id != null) {
			fields.addProperty("id", id);
		}
		return readCosmetics(link.request("equip", fields, STORE_MILLIS, MAX_STORE_REPLY));
	}

	/** The account's badges and the one others see (the Flint app's {@code /me}); a list of nulls when it has none. */
	public Badges badges(String playing) throws LinkException {
		JsonObject fields = new JsonObject();
		fields.addProperty("playing", playing);
		return readBadges(link.request("badges", fields, STORE_MILLIS, MAX_FRIENDS_REPLY));
	}

	/** Asks the Flint app to save {@code tag} (one of {@link #badges}) as the badge others see; the Store's answer. */
	public Badges badgeSet(String playing, String tag) throws LinkException {
		JsonObject fields = new JsonObject();
		fields.addProperty("playing", playing);
		fields.addProperty("tag", tag);
		return readBadges(link.request("badgeSet", fields, STORE_MILLIS, MAX_FRIENDS_REPLY));
	}

	/** The app's badges answer: plain names only ({@code a-z}, {@code _}), at most 32; anything else reads as no list. */
	static Badges readBadges(JsonObject reply) {
		JsonElement list = reply.get("badges");
		if (list == null || !list.isJsonArray()) {
			return new Badges(null, null);
		}
		List<String> names = new ArrayList<>();
		for (JsonElement e : list.getAsJsonArray()) {
			if (names.size() >= 32) {
				break;
			}
			if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() && badgeName(e.getAsString())) {
				names.add(e.getAsString());
			}
		}
		JsonElement chosen = reply.get("badge");
		String badge = chosen != null && chosen.isJsonPrimitive() && chosen.getAsJsonPrimitive().isString() && badgeName(chosen.getAsString())
			? chosen.getAsString() : null;
		return new Badges(List.copyOf(names), badge);
	}

	private static boolean badgeName(String name) {
		return !name.isEmpty() && name.length() <= 32 && name.chars().allMatch(c -> (c >= 'a' && c <= 'z') || c == '_');
	}

	/**
	 * Puts these emotes on the wheel ({@code slots}: 8 places, an emote id or "" for empty); the items after it. A Flint app
	 * without the wheel answers "bad request".
	 */
	public Cosmetics emotes(String playing, List<String> slots) throws LinkException {
		JsonObject fields = new JsonObject();
		fields.addProperty("playing", playing);
		JsonArray wheel = new JsonArray();
		for (int i = 0; i < CosmeticKinds.EMOTE_SLOTS; i++) {
			String id = i < slots.size() ? cosmeticId(slots.get(i)) : null;
			if (id == null) {
				wheel.add(com.google.gson.JsonNull.INSTANCE);
			} else {
				wheel.add(id);
			}
		}
		fields.add("slots", wheel);
		return readCosmetics(link.request("emotes", fields, STORE_MILLIS, MAX_STORE_REPLY));
	}

	// ---------- the skin changer (the launcher's skin_library.rs) ----------

	/** The skins added for the account the game plays as, newest first. */
	public List<Skin> skins(String playing) throws LinkException {
		JsonObject fields = new JsonObject();
		fields.addProperty("playing", playing);
		return readSkins(link.request("skinsList", fields, QUICK_MILLIS, MAX_FRIENDS_REPLY));
	}

	/** Adds a skin by a Minecraft username or an image address (one of them); never applied. The list after it. */
	public List<Skin> addSkin(String playing, @Nullable String username, @Nullable String url) throws LinkException {
		JsonObject fields = new JsonObject();
		fields.addProperty("playing", playing);
		if (username != null) {
			fields.addProperty("username", username);
		} else if (url != null) {
			fields.addProperty("url", url);
		}
		return readSkins(link.request("skinAdd", fields, SKIN_MILLIS, MAX_FRIENDS_REPLY));
	}

	/** Takes a skin out of the list; the list after it. */
	public List<Skin> removeSkin(String playing, String id) throws LinkException {
		JsonObject fields = new JsonObject();
		fields.addProperty("playing", playing);
		fields.addProperty("id", id);
		return readSkins(link.request("skinRemove", fields, QUICK_MILLIS, MAX_FRIENDS_REPLY));
	}

	/** A listed skin's PNG. */
	public byte[] skinArt(String playing, String id) throws LinkException {
		JsonObject fields = new JsonObject();
		fields.addProperty("playing", playing);
		fields.addProperty("id", id);
		return readArt(link.request("skinArt", fields, QUICK_MILLIS, MAX_SKIN_REPLY));
	}

	/** Puts a listed skin on the account's Minecraft profile with the {@code variant} arm model (classic or slim). */
	public void applySkin(String playing, String id, String variant) throws LinkException {
		JsonObject fields = new JsonObject();
		fields.addProperty("playing", playing);
		fields.addProperty("id", id);
		fields.addProperty("variant", "slim".equals(variant) ? "slim" : "classic");
		link.request("skinApply", fields, SKIN_MILLIS, 4096);
	}

	static List<Skin> readSkins(JsonObject reply) {
		List<Skin> skins = new ArrayList<>();
		for (JsonObject entry : objects(reply, "skins", MAX_SKINS)) {
			String id = string(entry, "id");
			String name = string(entry, "name");
			if (id != null && id.matches("[0-9a-f]{64}") && name != null) {
				String origin = string(entry, "origin");
				skins.add(new Skin(id, clean(name, 40, false), oneOf(entry, "source", List.of("username", "url"), "url"),
					origin == null ? "" : clean(origin, 300, false), oneOf(entry, "variant", List.of("classic", "slim"), "classic"),
					bool(entry, "legacy"), Math.max(0, number(entry, "addedAt"))));
			}
		}
		return List.copyOf(skins);
	}

	/** The PNG of an item the account owns, as the Store hashed it. */
	public byte[] art(String playing, String id) throws LinkException {
		JsonObject fields = new JsonObject();
		fields.addProperty("playing", playing);
		fields.addProperty("id", id);
		return readArt(link.request("cosmeticArt", fields, STORE_MILLIS, MAX_ART_REPLY));
	}

	// ---------- 3D cosmetics' files and the emote room ----------

	/** A 3D cosmetic's file is at most 2 MiB (a texture): as base64 in a JSON line, about 2.8 MiB. */
	static final int MAX_MODEL_REPLY = 3 * 1024 * 1024;

	/**
	 * A file ({@code part}: geometry, texture, animation, thumbnail) of a 3D cosmetic {@code playing} owns or the Store lists,
	 * as the bytes Flint checked against the Store's SHA-256 and size.
	 */
	public byte[] modelFile(String playing, String id, String part) throws LinkException {
		JsonObject fields = new JsonObject();
		fields.addProperty("playing", playing);
		fields.addProperty("id", id);
		fields.addProperty("part", part);
		String data = string(link.request("modelFile", fields, STORE_MILLIS, MAX_MODEL_REPLY), "base64");
		if (data == null) {
			throw new LinkException("Flint sent a file this game can't read.", false);
		}
		try {
			return java.util.Base64.getDecoder().decode(data);
		} catch (IllegalArgumentException e) {
			throw new LinkException("Flint sent a file this game can't read.", false);
		}
	}

	/**
	 * The game playing as {@code playing} joined {@code server} (the address after Minecraft's SRV lookup, {@code host:port}),
	 * or left it ({@code null}): Flint opens or closes the server's emote room.
	 */
	public JsonObject emoteRoom(String playing, @Nullable String server) throws LinkException {
		JsonObject fields = new JsonObject();
		fields.addProperty("playing", playing);
		if (server != null) {
			fields.addProperty("server", server);
		}
		return link.request("emoteRoom", fields, 5_000, 4096);
	}

	/** Tells the room this game started emote {@code cosmeticId} ({@code kind} "emote") or stopped ({@code kind} "stop"). */
	public JsonObject emoteSend(String playing, String kind, @Nullable String cosmeticId) throws LinkException {
		JsonObject fields = new JsonObject();
		fields.addProperty("playing", playing);
		fields.addProperty("kind", kind);
		if (cosmeticId != null) {
			fields.addProperty("cosmeticId", cosmeticId);
		}
		return link.request("emoteSend", fields, 5_000, 4096);
	}

	/**
	 * The room's events after {@code since} (other players' emotes and stops, this game's refused ones), waiting up to
	 * {@code waitMs} (at most 25 s) for one: {@code {"events": [...], "seq", "live", "items": {id: item}}}.
	 */
	public JsonObject emoteEvents(String playing, long since, int waitMs) throws LinkException {
		int wait = Math.max(0, Math.min(waitMs, 25_000));
		JsonObject fields = new JsonObject();
		fields.addProperty("playing", playing);
		fields.addProperty("since", since);
		fields.addProperty("waitMs", wait);
		return link.request("emoteEvents", fields, wait + 10_000, MAX_FRIENDS_REPLY);
	}

	// ---------- reading answers ----------

	static Friends readFriends(JsonObject reply, @Nullable String chatWith) {
		String phase = oneOf(reply, "phase", List.of("signed_out", "connecting", "unavailable", "ready", "error"), "error");
		JsonElement meJson = reply.get("me");
		Me me = meJson != null && meJson.isJsonObject() ? readMe(meJson.getAsJsonObject()) : null;
		List<Friend> friends = new ArrayList<>();
		for (JsonObject entry : objects(reply, "friends", MAX_FRIENDS)) {
			String uuid = uuid(entry, "uuid");
			String name = name(entry, "name");
			if (uuid != null && name != null) {
				JsonElement last = entry.get("last");
				friends.add(new Friend(uuid, name, oneOf(entry, "status", FRIEND_STATUSES, "offline"), bool(entry, "inGame"),
					Math.max(0, number(entry, "lastSeen")), bool(entry, "pinned"), (int) Math.min(99_999, Math.max(0, number(entry, "unread"))),
					last != null && last.isJsonObject() ? readLast(last.getAsJsonObject()) : null));
			}
		}
		Chat chat = null;
		JsonElement chatJson = reply.get("chat");
		if (chatWith != null && chatJson != null && chatJson.isJsonObject()) {
			JsonObject c = chatJson.getAsJsonObject();
			if (chatWith.equals(uuid(c, "with"))) {
				List<Message> messages = new ArrayList<>();
				for (JsonObject entry : objects(c, "messages", MAX_MESSAGES)) {
					Message message = readMessage(entry);
					if (message != null && (message.from().equals(chatWith) || message.to().equals(chatWith))) {
						messages.add(message);
					}
				}
				messages.sort((a, b) -> Long.compare(a.id(), b.id()));
				chat = new Chat(chatWith, List.copyOf(messages), bool(c, "loaded"), bool(c, "more"));
			}
		}
		String error = string(reply, "error");
		return new Friends(!reply.has("configured") || bool(reply, "configured"), phase, bool(reply, "testIdentity"), me, List.copyOf(friends),
			readRequests(reply, "incoming"), readRequests(reply, "outgoing"), bool(reply, "offline"), bool(reply, "stale"),
			error == null ? null : code(error), chat, readTyping(reply), readUploads(reply), GroupsLink.read(reply, chatWith), GroupsLink.invitesRev(reply),
			GroupsLink.inviteSummary(reply));
	}

	/** The most uploads an answer lists (the app keeps few). */
	static final int MAX_UPLOADS = 20;
	/** 5 MB, the server's {@code social_attachment_max_bytes}. */
	public static final long MAX_FILE = 5_242_880L;

	/** An answer's {@code uploads} (an app before 1.0.9 sends none). */
	static List<Upload> readUploads(JsonObject reply) {
		List<Upload> out = new ArrayList<>();
		for (JsonObject entry : objects(reply, "uploads", MAX_UPLOADS)) {
			String clientId = string(entry, "clientId");
			String to = uuid(entry, "to");
			String name = fileName(string(entry, "name"));
			String state = string(entry, "state");
			if (clientId == null || !clientId.matches("[0-9a-fA-F-]{1,64}") || to == null || name == null || state == null || !Upload.STATES.contains(state)) {
				continue;
			}
			long size = Math.max(0, number(entry, "size"));
			long sent = Math.max(0, Math.min(size, number(entry, "sent")));
			String error = string(entry, "error");
			JsonElement messageId = entry.get("messageId");
			out.add(new Upload(clientId.toLowerCase(Locale.ROOT), to, name, size, sent, state, error == null ? null : code(error),
				messageId != null && messageId.isJsonPrimitive() && messageId.getAsJsonPrimitive().isNumber() ? Math.max(-1, number(entry, "messageId")) : -1));
		}
		return List.copyOf(out);
	}

	static @Nullable Last readLast(JsonObject entry) {
		JsonElement idJson = entry.get("id");
		if (idJson == null || !idJson.isJsonPrimitive() || !idJson.getAsJsonPrimitive().isNumber()) {
			return null;
		}
		String body = string(entry, "body");
		String kind = string(entry, "attachment");
		return new Last(Math.max(0, number(entry, "id")), bool(entry, "mine"), body == null ? "" : clean(body, 120, false), bool(entry, "sensitive"),
			kind != null && Attachment.KINDS.contains(kind) ? kind : null, Math.max(0, number(entry, "at")));
	}

	/** A message's {@code attachment}, checked: a UUID id, a known kind, a clean name and type; null when missing or malformed. */
	static @Nullable Attachment readAttachment(@Nullable JsonElement value) {
		if (value == null || !value.isJsonObject()) {
			return null;
		}
		JsonObject a = value.getAsJsonObject();
		String id = attachmentId(string(a, "id"));
		String name = fileName(string(a, "name"));
		String kind = string(a, "kind");
		if (id == null || kind == null || !Attachment.KINDS.contains(kind)) {
			return null;
		}
		String type = string(a, "type");
		type = type == null ? "" : type.toLowerCase(Locale.ROOT);
		if (!type.matches("[a-z0-9.+-]{1,40}/[a-z0-9.+-]{1,60}")) {
			type = "application/octet-stream";
		}
		int width = (int) Math.max(0, Math.min(65_535, number(a, "width")));
		int height = (int) Math.max(0, Math.min(65_535, number(a, "height")));
		return new Attachment(id, name == null ? "file" : name, kind, type, Math.max(0, number(a, "size")), width, height, bool(a, "deleted"));
	}

	/** An attachment id as the server writes them (a UUID, with or without dashes), lowercase. */
	public static @Nullable String attachmentId(@Nullable String id) {
		if (id == null) {
			return null;
		}
		String lower = id.toLowerCase(Locale.ROOT);
		return lower.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}") || lower.matches("[0-9a-f]{32}") ? lower : null;
	}

	/** A file name as the server keeps it: no control or path characters, at most 100 characters; null when nothing is left. */
	public static @Nullable String fileName(@Nullable String name) {
		if (name == null) {
			return null;
		}
		StringBuilder out = new StringBuilder();
		String kept = clean(name, 200, false);
		for (int i = 0; i < kept.length() && out.length() < 100; i++) {
			char c = kept.charAt(i);
			if ("/\\:*?\"<>|".indexOf(c) < 0) {
				out.append(c);
			}
		}
		String trimmed = out.toString().strip();
		while (trimmed.endsWith(".") || trimmed.endsWith(" ")) {
			trimmed = trimmed.substring(0, trimmed.length() - 1);
		}
		return trimmed.isEmpty() ? null : trimmed;
	}

	/** The uuids in an answer's {@code typing} (an app before typing sends none): at most one per friend the game can list. */
	static List<String> readTyping(JsonObject reply) {
		JsonElement value = reply.get("typing");
		if (value == null || !value.isJsonArray()) {
			return List.of();
		}
		List<String> out = new ArrayList<>();
		for (JsonElement e : value.getAsJsonArray()) {
			String uuid = e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? canonical(e.getAsString()) : null;
			if (uuid != null && !out.contains(uuid) && out.size() < MAX_FRIENDS) {
				out.add(uuid);
			}
		}
		return List.copyOf(out);
	}

	static @Nullable Me readMe(JsonObject me) {
		String uuid = uuid(me, "uuid");
		String name = name(me, "name");
		if (uuid == null || name == null) {
			return null;
		}
		JsonElement allow = me.get("allowRequests");
		String lastSeen = string(me, "lastSeen");
		String gifts = string(me, "gifts");
		return new Me(uuid, name, oneOf(me, "status", MY_STATUSES, "online"), allow == null || !allow.isJsonPrimitive() || bool(me, "allowRequests"),
			lastSeen != null && LAST_SEEN.contains(lastSeen) ? lastSeen : null, gifts != null && GIFTS.contains(gifts) ? gifts : null);
	}

	private static List<Request> readRequests(JsonObject reply, String key) {
		List<Request> requests = new ArrayList<>();
		for (JsonObject entry : objects(reply, key, MAX_REQUESTS)) {
			JsonPrimitive id = requestId(entry.get("id"));
			String uuid = uuid(entry, "uuid");
			String name = name(entry, "name");
			if (id != null && uuid != null && name != null) {
				requests.add(new Request(id, uuid, name, Math.max(0, number(entry, "at"))));
			}
		}
		return List.copyOf(requests);
	}

	/** A request id as Flint sends it back: a whole number, or 1–64 letters, digits and dashes. */
	static @Nullable JsonPrimitive requestId(@Nullable JsonElement id) {
		if (id == null || !id.isJsonPrimitive()) {
			return null;
		}
		JsonPrimitive p = id.getAsJsonPrimitive();
		if (p.isNumber()) {
			try {
				return new JsonPrimitive(p.getAsBigDecimal().longValueExact());
			} catch (ArithmeticException | NumberFormatException e) {
				return null;
			}
		}
		if (p.isString() && p.getAsString().matches("[A-Za-z0-9-]{1,64}")) {
			return p;
		}
		return null;
	}

	static @Nullable Message readMessage(JsonObject entry) {
		JsonElement idJson = entry.get("id");
		long id;
		try {
			id = idJson != null && idJson.isJsonPrimitive() ? idJson.getAsJsonPrimitive().getAsBigDecimal().longValueExact() : -1;
		} catch (ArithmeticException | NumberFormatException e) {
			id = -1;
		}
		String from = uuid(entry, "from");
		String to = uuid(entry, "to");
		String body = string(entry, "body");
		if (id < 0 || from == null || to == null || body == null) {
			return null;
		}
		return new Message(id, from, to, clean(body, MAX_BODY, true), bool(entry, "sensitive"), Math.max(0, number(entry, "at")), bool(entry, "read"),
			readAttachment(entry.get("attachment")));
	}

	static Cosmetics readCosmetics(JsonObject reply) {
		List<Item> items = readItems(reply, "items", true);
		List<Item> shop = readItems(reply, "shop", false);
		Map<String, String> equipped = new LinkedHashMap<>();
		JsonElement worn = reply.get("equipped");
		if (worn != null && worn.isJsonObject()) {
			for (String slot : SLOTS) {
				String id = cosmeticId(string(worn.getAsJsonObject(), slot));
				if (id != null) {
					equipped.put(slot, id);
				}
			}
		}
		String problem = string(reply, "problem");
		String store = string(reply, "storeUrl");
		// The emote wheel: 8 places, each an owned emote (else empty); null from a Flint app without it.
		List<String> emotes = null;
		JsonElement wheel = reply.get("emotes");
		if (wheel != null && wheel.isJsonArray()) {
			JsonArray places = wheel.getAsJsonArray();
			List<String> out = new ArrayList<>();
			for (int i = 0; i < CosmeticKinds.EMOTE_SLOTS; i++) {
				JsonElement e = i < places.size() ? places.get(i) : null;
				String id = e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? cosmeticId(e.getAsString()) : null;
				boolean owned = false;
				for (Item item : items) {
					owned |= item.id().equals(id) && "emote".equals(item.kind());
				}
				out.add(owned ? id : "");
			}
			emotes = List.copyOf(out);
		}
		return new Cosmetics(store != null && store.matches("https?://[A-Za-z0-9.:\\[\\]-]{1,200}") ? store : "https://store.flintclient.com",
			items, Collections.unmodifiableMap(equipped), bool(reply, "stale"), problem == null ? null : clean(problem, 300, false),
			reply.get("version") instanceof JsonPrimitive v && v.isNumber() ? Math.max(-1, number(reply, "version")) : -1, shop, emotes);
	}

	/**
	 * The items listed under {@code key}: {@code items} (owned) or {@code shop} (the Store's others the account doesn't own,
	 * with their Merit price). Every kind the Store sends is kept (an older name read as today's,
	 * {@link CosmeticKinds#normalize}); one without a name or id is left out, and an id listed twice counts once.
	 */
	private static List<Item> readItems(JsonObject reply, String key, boolean owned) {
		List<Item> items = new ArrayList<>();
		java.util.Set<String> seen = new java.util.HashSet<>();
		for (JsonObject entry : objects(reply, key, MAX_ITEMS)) {
			String id = cosmeticId(string(entry, "id"));
			String kind = CosmeticKinds.normalize(string(entry, "kind"));
			String name = string(entry, "name");
			if (id != null && kind != null && name != null && seen.add(id)) {
				JsonElement art = entry.get("art");
				long version = art != null && art.isJsonPrimitive() && art.getAsJsonPrimitive().isNumber() ? Math.max(0, number(entry, "art")) : -1;
				String from = string(entry, "giftFrom");
				JsonElement animation = entry.get("animation");
				JsonElement model = entry.get("model");
				JsonElement price = entry.get("priceCoins");
				long added = Math.max(0, number(entry, "addedAt"));
				String unlock = owned ? null : string(entry, "unlock");
				// The Store's slug: its item page (/cosmetics/<slug>/) is where "Get it in the Flint Store" goes.
				String slug = string(entry, "slug");
				String granted = string(entry, "grantedAt");
				JsonElement minorJson = entry.get("priceMinor");
				double minorValue = minorJson != null && minorJson.isJsonPrimitive() && minorJson.getAsJsonPrimitive().isNumber() ? minorJson.getAsDouble() : -1;
				long minor = minorValue >= 0 && minorValue < 1e12 && minorValue == Math.rint(minorValue) ? (long) minorValue : -1;
				String code = string(entry, "currency");
				String currency = minor >= 0 && code != null && code.matches("[A-Z]{3}") ? code : null;
				if (added == 0 && granted != null) {
					try {
						added = java.time.Instant.parse(granted).toEpochMilli();
					} catch (RuntimeException ignored) {
						// Not a time: the Store's order stands.
					}
				}
				items.add(new Item(id, clean(name, 120, false), kind, bool(entry, "gift"), from == null ? null : clean(from, MAX_NAME, false),
					bool(entry, "test"), version, animation != null && animation.isJsonObject() ? animation.getAsJsonObject()
						// A listed item the Store says is animated (its frames are only for owners): marked, for the Animated filter.
						: !owned && bool(entry, "animated") ? new JsonObject() : null, owned,
					price != null && price.isJsonPrimitive() && price.getAsJsonPrimitive().isNumber() ? Math.max(0, number(entry, "priceCoins")) : -1,
					added, model != null && model.isJsonObject() ? model.getAsJsonObject() : null,
					unlock != null && unlock.matches("[a-z_]{1,32}") ? unlock : null,
					slug != null && slug.matches("[a-z0-9][a-z0-9-]{0,79}") ? slug : null,
					// The real-money price (a Flint app from 1.0.5 on), read leniently: both or neither, only for what isn't owned.
					!owned && currency != null ? minor : -1, owned ? null : currency));
			}
		}
		return List.copyOf(items);
	}

	static byte[] readArt(JsonObject reply) throws LinkException {
		String png = string(reply, "png");
		if (png == null || png.length() > MAX_ART_BYTES * 4 / 3 + 8) {
			throw new LinkException("Flint sent a picture this game can't read.", false);
		}
		byte[] bytes;
		try {
			bytes = Base64.getDecoder().decode(png);
		} catch (IllegalArgumentException e) {
			throw new LinkException("Flint sent a picture this game can't read.", false);
		}
		if (bytes.length < 8 || bytes.length > MAX_ART_BYTES || (bytes[0] & 0xFF) != 0x89 || bytes[1] != 'P' || bytes[2] != 'N' || bytes[3] != 'G') {
			throw new LinkException("Flint sent a picture this game can't read.", false);
		}
		return bytes;
	}

	// ---------- small checks ----------

	/** A Minecraft UUID in Flint's form (32 lowercase hex), from either spelling; null for anything else. */
	public static @Nullable String canonical(@Nullable String uuid) {
		if (uuid == null || uuid.length() > 36) {
			return null;
		}
		String hex = uuid.replace("-", "").toLowerCase(Locale.ROOT);
		return hex.matches("[0-9a-f]{32}") ? hex : null;
	}

	/** A Store cosmetic id: a UUID with its dashes, lowercase. */
	static @Nullable String cosmeticId(@Nullable String id) {
		return id != null && id.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}") ? id.toLowerCase(Locale.ROOT) : null;
	}

	/** An error as Flint codes it ({@code not_on_flint}, {@code offline}…): letters, digits and underscores, short. */
	public static String code(String error) {
		StringBuilder out = new StringBuilder();
		for (int i = 0; i < error.length() && out.length() < 40; i++) {
			char c = error.charAt(i);
			if (c < 128 && (Character.isLetterOrDigit(c) || c == '_')) {
				out.append(c);
			}
		}
		return out.length() == 0 ? "invalid" : out.toString();
	}

	/** {@code text} without control characters (newlines kept in a message), at most {@code max} characters. */
	static String clean(String text, int max, boolean newlines) {
		StringBuilder out = new StringBuilder(Math.min(text.length(), max));
		for (int i = 0; i < text.length() && out.length() < max; i++) {
			char c = text.charAt(i);
			if (c == '§') {
				// A Minecraft formatting code (§ and the letter after it, as Minecraft strips them): a friend's text never
				// colours, hides or scrambles what the game draws.
				i++;
			} else if (c == '\n' && newlines) {
				out.append(c);
			} else if (c == '\t') {
				out.append(' ');
			} else if (c >= ' ' && c != 0x7F && !(c >= 0x80 && c < 0xA0) && c != 0x202E && c != 0x202D) {
				out.append(c);
			}
		}
		if (out.length() > 0 && Character.isHighSurrogate(out.charAt(out.length() - 1))) {
			out.setLength(out.length() - 1);
		}
		return out.toString();
	}

	private static @Nullable String name(JsonObject object, String key) {
		String value = string(object, key);
		if (value == null) {
			return null;
		}
		String name = clean(value, MAX_NAME, false).strip();
		return name.isEmpty() ? null : name;
	}

	private static @Nullable String uuid(JsonObject object, String key) {
		return canonical(string(object, key));
	}

	private static String oneOf(JsonObject object, String key, List<String> allowed, String otherwise) {
		String value = string(object, key);
		return value != null && allowed.contains(value) ? value : otherwise;
	}

	private static List<JsonObject> objects(JsonObject object, String key, int max) {
		JsonElement value = object.get(key);
		if (value == null || !value.isJsonArray()) {
			return List.of();
		}
		JsonArray array = value.getAsJsonArray();
		List<JsonObject> out = new ArrayList<>(Math.min(array.size(), max));
		for (int i = 0; i < array.size() && out.size() < max; i++) {
			if (array.get(i).isJsonObject()) {
				out.add(array.get(i).getAsJsonObject());
			}
		}
		return out;
	}

	static @Nullable String string(JsonObject object, String key) {
		JsonElement value = object.get(key);
		return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : null;
	}

	private static boolean bool(JsonObject object, String key) {
		JsonElement value = object.get(key);
		return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean() && value.getAsBoolean();
	}

	private static long number(JsonObject object, String key) {
		JsonElement value = object.get(key);
		if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
			return 0;
		}
		try {
			double d = value.getAsDouble();
			return Double.isFinite(d) ? (long) Math.max(Long.MIN_VALUE / 2, Math.min(Long.MAX_VALUE / 2, d)) : 0;
		} catch (NumberFormatException e) {
			return 0;
		}
	}
}

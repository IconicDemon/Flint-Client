package com.flintclient.client.module.social;

import com.flintclient.client.module.account.LauncherLink.LinkException;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * Friends group chats and invite rewards for the game (1.0.9), over the same game link as Friends: no op of their own. The
 * {@code friends} answer carries {@code groups} and {@code groupChat}; both are absent while the server has groups off or the
 * Flint app is older, and then the game shows no group anywhere. {@code friendsAction} runs groupSend, groupHistory, groupRead,
 * groupAttach, invites and inviteRedeem. In game the player reads the groups and writes in them; making and managing a group,
 * and entering someone's invite code, stay in the Flint app.
 *
 * <p>Answers are untrusted, as in {@link SocialLink}: ids are 32 hex digits, roles and kinds one of the known ones, text cleaned
 * and cut short, lists capped, and anything malformed left out. Calls block: run them off the render thread. Platform-free.
 */
public final class GroupsLink {
	/** The server's caps: 30 groups a player, 20 members a group. */
	public static final int MAX_GROUPS = 30;
	public static final int MAX_MEMBERS = 20;
	/** The open group's newest messages in an answer. */
	static final int MAX_CHAT = 50;
	/** An older page (the app sends 30). */
	static final int MAX_PAGE = 60;
	public static final int MAX_GROUP_NAME = 48;
	public static final List<String> ROLES = List.of("owner", "admin", "member");
	/** A group message's file kinds (the list's {@code last.attachment}). */
	public static final List<String> LAST_FILES = List.of("image", "video", "audio", "file");
	/** The badge colours for a group without an icon (the app's palette, in its order). */
	static final int[] PALETTE = {0xFFFF7A1A, 0xFFE5484D, 0xFFD6409F, 0xFF8E4EC6, 0xFF3E63DD, 0xFF0090FF, 0xFF12A594, 0xFF30A46C, 0xFFFFB224,
		0xFF8D8D8D};
	/** Messages close together from one member form a run: their name shows once, over its first. */
	public static final long RUN_MILLIS = 5 * 60_000;

	private GroupsLink() {
	}

	// ---------- what the game is told ----------

	/** The player's groups (newest activity first, as the app sorts them) and the open group's chat, if any. */
	public record Groups(List<Group> list, @Nullable GroupChat chat) {
		public @Nullable Group group(String id) {
			for (Group group : list) {
				if (group.id().equals(id)) {
					return group;
				}
			}
			return null;
		}

		/** What the Friends button counts for groups: unread messages in groups that aren't muted. */
		public int badge() {
			int count = 0;
			for (Group group : list) {
				count += group.muted() ? 0 : group.unread();
			}
			return count;
		}
	}

	/**
	 * One group. {@code icon}: an emoji, {@code "color:#rrggbb"}, or empty (a colour from the id then); {@code role} the player's
	 * own; {@code muted}: no notices and no count on the Friends button (the row still shows it).
	 */
	public record Group(String id, String name, String icon, String role, boolean muted, List<Member> members, int unread, @Nullable Last last) {
		public @Nullable Member member(@Nullable String uuid) {
			for (Member member : members) {
				if (member.uuid().equals(uuid)) {
					return member;
				}
			}
			return null;
		}

		/** The member called {@code name} (a {@code last} names its sender only by name), or null. */
		public @Nullable Member named(String name) {
			for (Member member : members) {
				if (member.name().equals(name)) {
					return member;
				}
			}
			return null;
		}

		/** The emoji to draw on the badge, or null (a colour badge). */
		public @Nullable String emoji() {
			return icon.isEmpty() || icon.startsWith("color:") ? null : icon;
		}

		/** The badge's colour: the icon's colour, or one from the id. */
		public int color() {
			if (icon.startsWith("color:#") && icon.length() == 13) {
				try {
					return 0xFF000000 | Integer.parseInt(icon.substring(7), 16);
				} catch (NumberFormatException e) {
					// The id's colour then.
				}
			}
			return colorOf(id);
		}

		/**
		 * Up to 3 members to show as stacked heads: not the player; whoever wrote last first, then the owner and admins, then the
		 * rest in the app's order.
		 */
		public List<Member> faces(@Nullable String playing) {
			List<Member> out = new ArrayList<>(3);
			if (last != null && !last.mine()) {
				Member writer = named(last.name());
				if (writer != null && !writer.uuid().equals(playing)) {
					out.add(writer);
				}
			}
			for (String role : ROLES) {
				for (Member member : members) {
					if (out.size() < 3 && role.equals(member.role()) && !member.uuid().equals(playing) && !out.contains(member)) {
						out.add(member);
					}
				}
			}
			return out;
		}
	}

	public record Member(String uuid, String name, String role, long readUpTo) {
	}

	/** A group's newest message, for its row: {@code body} at most 120 characters (empty when private); {@code attachment} a kind. */
	public record Last(long id, boolean mine, String name, String kind, String body, boolean sensitive, @Nullable String attachment, long at,
		@Nullable SystemEvent system) {
	}

	/**
	 * A message in a group. {@code from} is null for a system line ({@code system} says what happened); {@code clientId} is on the
	 * sender's own copy only; {@code attachment} has a DM attachment's shape (fetched with the same action).
	 */
	public record Message(long id, String group, @Nullable String from, String fromName, String body, boolean sensitive, long at,
		@Nullable String clientId, SocialLink.@Nullable Attachment attachment, @Nullable SystemEvent system) {
		public boolean isSystem() {
			return system != null;
		}
	}

	/** What a system line is about: {@code event} (created, added, renamed…), who did it, whom, and a new name. */
	public record SystemEvent(String event, @Nullable String by, String byName, List<String> uuids, List<String> names, @Nullable String name) {
	}

	/** The open group's latest messages (oldest first); {@code more}: the app has older ones. */
	public record GroupChat(String group, List<Message> messages, boolean loaded, boolean more) {
	}

	/** An older page; {@code complete}: nothing before it. */
	public record Page(List<Message> messages, boolean complete) {
	}

	/**
	 * Invite rewards: the player's code (and {@code link}, which may be empty), the play time a friend needs to count, how many
	 * counted, each friend invited, the tiers (1, 3, 5) with what they give, and who invited the player. {@code enabled} false:
	 * show nothing. Amounts come from the server only.
	 */
	public record InviteView(boolean enabled, String code, String link, long neededSeconds, int claimDays, int counted, List<Invited> invited,
		List<Tier> tiers, boolean canEnterCode, @Nullable String invitedBy) {
		public @Nullable Tier tier(int tier) {
			for (Tier t : tiers) {
				if (t.tier() == tier) {
					return t;
				}
			}
			return null;
		}

		/** The tiers ready to claim. */
		public int ready() {
			int n = 0;
			for (Tier t : tiers) {
				n += "ready".equals(t.state()) ? 1 : 0;
			}
			return n;
		}
	}

	/** A friend who used the player's code: {@code state} playing, counted or not_counted ({@code reason} same_device, same_network). */
	public record Invited(String uuid, String name, long at, String state, long playedSeconds, @Nullable String reason) {
	}

	/** A reward tier: {@code state} claimed, ready or locked; the cosmetic (its name) or none. */
	public record Tier(int tier, long merit, @Nullable String cosmeticId, @Nullable String cosmeticName, String state) {
	}

	/**
	 * The invite meter's live summary in a {@code friends} answer (next to {@code invitesRev}): how many friends count and each
	 * tier's Merit and state. Enough to move the meter before the full {@code invites} answer comes.
	 */
	public record InviteSummary(int count, List<Tier> tiers) {
	}

	/** What a claim gave. */
	public record Redeemed(int tier, long merit, @Nullable String cosmetic) {
	}

	// ---------- reading answers ----------

	/**
	 * The live invite signal of a {@code friends} answer: {@code invitesRev}, which the app bumps (with the answer's revision, so
	 * a held poll returns at once) whenever the invite rewards change, a friend signing up or counting, a reward coming ready or
	 * claimed. -1 when absent or malformed (an app without it: the invite card only polls then).
	 */
	public static long invitesRev(JsonObject reply) {
		JsonElement value = reply.get("invitesRev");
		if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
			return -1;
		}
		long rev = number(reply, "invitesRev");
		return rev >= 0 ? rev : -1;
	}

	/**
	 * The live invite summary of a {@code friends} answer: {@code "invites": {"count", "tiers": [{"at", "merit", "state"}]}}; null
	 * when absent, null or malformed (invites off or unknown: the full {@code invites} answer says which).
	 */
	public static @Nullable InviteSummary inviteSummary(JsonObject reply) {
		JsonElement value = reply.get("invites");
		if (value == null || !value.isJsonObject()) {
			return null;
		}
		JsonObject v = value.getAsJsonObject();
		List<Tier> tiers = new ArrayList<>();
		for (JsonObject entry : objects(v, "tiers", 8)) {
			int at = (int) number(entry, "at");
			if (at >= 1 && at <= 99) {
				tiers.add(new Tier(at, Math.max(0, number(entry, "merit")), null, null, oneOf(entry, "state", List.of("claimed", "ready", "locked"),
					"locked")));
			}
		}
		tiers.sort((a, b) -> Integer.compare(a.tier(), b.tier()));
		return new InviteSummary((int) Math.max(0, Math.min(999, number(v, "count"))), List.copyOf(tiers));
	}

	/**
	 * {@code view} moved to the live summary: its count, and its tiers' Merit and states (each tier's cosmetic kept); the code,
	 * link and people stay until the full answer comes.
	 */
	public static InviteView merged(InviteView view, InviteSummary live) {
		List<Tier> tiers = new ArrayList<>();
		for (Tier t : live.tiers()) {
			Tier before = view.tier(t.tier());
			tiers.add(before == null ? t : new Tier(t.tier(), t.merit(), before.cosmeticId(), before.cosmeticName(), t.state()));
		}
		return new InviteView(view.enabled(), view.code(), view.link(), view.neededSeconds(), view.claimDays(), live.count(), view.invited(),
			tiers.isEmpty() ? view.tiers() : List.copyOf(tiers), view.canEnterCode(), view.invitedBy());
	}

	/**
	 * The {@code groups} and {@code groupChat} of a {@code friends} answer; null when it has no {@code groups} list (the server
	 * has groups off, or the app is older): the game shows no group then. {@code chatWith}: the id the game asked about; a
	 * {@code groupChat} for anything else is ignored.
	 */
	public static @Nullable Groups read(JsonObject reply, @Nullable String chatWith) {
		JsonElement listJson = reply.get("groups");
		if (listJson == null || !listJson.isJsonArray()) {
			return null;
		}
		List<Group> list = new ArrayList<>();
		List<String> seen = new ArrayList<>();
		for (JsonObject entry : objects(reply, "groups", MAX_GROUPS)) {
			Group group = readGroup(entry);
			if (group != null && !seen.contains(group.id())) {
				seen.add(group.id());
				list.add(group);
			}
		}
		GroupChat chat = null;
		JsonElement chatJson = reply.get("groupChat");
		if (chatWith != null && chatJson != null && chatJson.isJsonObject()) {
			JsonObject c = chatJson.getAsJsonObject();
			if (chatWith.equals(SocialLink.canonical(SocialLink.string(c, "group"))) && seen.contains(chatWith)) {
				chat = new GroupChat(chatWith, messages(c, "messages", chatWith, MAX_CHAT), bool(c, "loaded"), bool(c, "more"));
			}
		}
		return new Groups(List.copyOf(list), chat);
	}

	static @Nullable Group readGroup(JsonObject entry) {
		String id = SocialLink.canonical(SocialLink.string(entry, "id"));
		if (id == null) {
			return null;
		}
		String name = text(entry, "name", MAX_GROUP_NAME);
		List<Member> members = new ArrayList<>();
		List<String> uuids = new ArrayList<>();
		for (JsonObject m : objects(entry, "members", MAX_MEMBERS)) {
			String uuid = SocialLink.canonical(SocialLink.string(m, "uuid"));
			String who = text(m, "name", SocialLink.MAX_NAME);
			if (uuid != null && !who.isEmpty() && !uuids.contains(uuid)) {
				uuids.add(uuid);
				members.add(new Member(uuid, who, oneOf(m, "role", ROLES, "member"), Math.max(0, number(m, "readUpTo"))));
			}
		}
		JsonElement lastJson = entry.get("last");
		Last last = lastJson != null && lastJson.isJsonObject() ? readLast(lastJson.getAsJsonObject()) : null;
		if (name.isEmpty()) {
			name = "Group";
		}
		return new Group(id, name, icon(SocialLink.string(entry, "icon")), oneOf(entry, "role", ROLES, "member"), bool(entry, "muted"),
			List.copyOf(members), (int) Math.min(99_999, Math.max(0, number(entry, "unread"))), last);
	}

	/** An icon as the app keeps it: {@code "color:#rrggbb"}, one short emoji, or empty (anything else is left out). */
	static String icon(@Nullable String icon) {
		if (icon == null || icon.isEmpty()) {
			return "";
		}
		if (icon.matches("color:#[0-9a-fA-F]{6}")) {
			return icon.toLowerCase(Locale.ROOT);
		}
		String kept = SocialLink.clean(icon, 16, false).strip();
		if (kept.isEmpty() || kept.length() > 16 || kept.codePoints().anyMatch(cp -> cp < 0x2000 && !(cp == 0x200D || cp == 0x20E3 || cp == '#'
			|| cp == '*' || cp >= '0' && cp <= '9' || cp == 0x00A9 || cp == 0x00AE))) {
			// Letters or words aren't an icon: the badge takes its colour instead.
			return "";
		}
		return kept;
	}

	static @Nullable Last readLast(JsonObject entry) {
		JsonElement idJson = entry.get("id");
		if (idJson == null || !idJson.isJsonPrimitive() || !idJson.getAsJsonPrimitive().isNumber()) {
			return null;
		}
		String kind = oneOf(entry, "kind", List.of("text", "system"), "text");
		String file = SocialLink.string(entry, "attachment");
		JsonElement systemJson = entry.get("system");
		SystemEvent system = "system".equals(kind) ? readSystem(systemJson) : null;
		if ("system".equals(kind) && system == null) {
			system = new SystemEvent("", null, "", List.of(), List.of(), null);
		}
		boolean sensitive = bool(entry, "sensitive");
		return new Last(Math.max(0, number(entry, "id")), bool(entry, "mine"), text(entry, "name", SocialLink.MAX_NAME), kind,
			sensitive || system != null ? "" : text(entry, "body", 120), sensitive, file != null && LAST_FILES.contains(file) ? file : null,
			Math.max(0, number(entry, "at")), system);
	}

	/** One message of {@code group} (another group's, or a malformed one: null). */
	static @Nullable Message readMessage(JsonObject entry, @Nullable String group) {
		JsonElement idJson = entry.get("id");
		if (idJson == null || !idJson.isJsonPrimitive() || !idJson.getAsJsonPrimitive().isNumber()) {
			return null;
		}
		long id = number(entry, "id");
		String in = SocialLink.canonical(SocialLink.string(entry, "group"));
		if (id <= 0 || in == null || group != null && !group.equals(in)) {
			return null;
		}
		boolean system = "system".equals(SocialLink.string(entry, "kind"));
		String from = system ? null : SocialLink.canonical(SocialLink.string(entry, "from"));
		if (!system && from == null) {
			return null;
		}
		SystemEvent event = system ? readSystem(entry.get("system")) : null;
		if (system && event == null) {
			event = new SystemEvent("", null, "", List.of(), List.of(), null);
		}
		String body = SocialLink.string(entry, "body");
		String clientId = SocialLink.string(entry, "clientId");
		return new Message(id, in, from, text(entry, "fromName", SocialLink.MAX_NAME), system || body == null ? "" : SocialLink.clean(body,
			SocialLink.MAX_BODY, true), !system && bool(entry, "sensitive"), Math.max(0, number(entry, "at")),
			clientId != null && clientId.matches("[0-9a-fA-F-]{1,64}") ? clientId.toLowerCase(Locale.ROOT) : null,
			system ? null : SocialLink.readAttachment(entry.get("attachment")), event);
	}

	static @Nullable SystemEvent readSystem(@Nullable JsonElement value) {
		if (value == null || !value.isJsonObject()) {
			return null;
		}
		JsonObject s = value.getAsJsonObject();
		String event = SocialLink.string(s, "event");
		List<String> uuids = new ArrayList<>();
		List<String> names = new ArrayList<>();
		JsonElement u = s.get("uuids");
		JsonElement n = s.get("names");
		if (u != null && u.isJsonArray()) {
			for (JsonElement e : u.getAsJsonArray()) {
				String id = e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? SocialLink.canonical(e.getAsString()) : null;
				if (uuids.size() < MAX_MEMBERS) {
					uuids.add(id == null ? "" : id);
				}
			}
		}
		if (n != null && n.isJsonArray()) {
			for (JsonElement e : n.getAsJsonArray()) {
				if (names.size() < MAX_MEMBERS) {
					names.add(e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? SocialLink.clean(e.getAsString(), SocialLink.MAX_NAME, false).strip() : "");
				}
			}
		}
		String newName = SocialLink.string(s, "name");
		return new SystemEvent(event == null ? "" : SocialLink.code(event).toLowerCase(Locale.ROOT), SocialLink.canonical(SocialLink.string(s, "by")),
			text(s, "byName", SocialLink.MAX_NAME), List.copyOf(uuids), List.copyOf(names),
			newName == null ? null : SocialLink.clean(newName, MAX_GROUP_NAME, false).strip());
	}

	static List<Message> messages(JsonObject object, String key, String group, int max) {
		List<Message> out = new ArrayList<>();
		List<Long> ids = new ArrayList<>();
		for (JsonObject entry : objects(object, key, max)) {
			Message m = readMessage(entry, group);
			if (m != null && !ids.contains(m.id())) {
				ids.add(m.id());
				out.add(m);
			}
		}
		out.sort((a, b) -> Long.compare(a.id(), b.id()));
		return List.copyOf(out);
	}

	/** An {@code invites} answer's view; null when it has none (an older app). */
	static @Nullable InviteView readInvites(JsonObject reply) {
		JsonElement value = reply.get("invites");
		if (value == null || !value.isJsonObject()) {
			return null;
		}
		JsonObject v = value.getAsJsonObject();
		if (!bool(v, "enabled")) {
			return new InviteView(false, "", "", 0, 0, 0, List.of(), List.of(), false, null);
		}
		List<Invited> invited = new ArrayList<>();
		for (JsonObject entry : objects(v, "invited", 50)) {
			String uuid = SocialLink.canonical(SocialLink.string(entry, "uuid"));
			String name = text(entry, "name", SocialLink.MAX_NAME);
			if (uuid != null && !name.isEmpty()) {
				String reason = SocialLink.string(entry, "reason");
				invited.add(new Invited(uuid, name, Math.max(0, number(entry, "at")), oneOf(entry, "state", List.of("playing", "counted", "not_counted"),
					"playing"), Math.max(0, number(entry, "playedSeconds")), reason != null && List.of("same_device", "same_network").contains(reason) ? reason : null));
			}
		}
		List<Tier> tiers = new ArrayList<>();
		for (JsonObject entry : objects(v, "tiers", 8)) {
			int tier = (int) number(entry, "tier");
			if (tier < 1 || tier > 99) {
				continue;
			}
			String cosmeticId = null;
			String cosmeticName = null;
			JsonElement cosmetic = entry.get("cosmetic");
			if (cosmetic != null && cosmetic.isJsonObject()) {
				String nameText = text(cosmetic.getAsJsonObject(), "name", 64);
				cosmeticName = nameText.isEmpty() ? null : nameText;
				String idText = SocialLink.string(cosmetic.getAsJsonObject(), "id");
				cosmeticId = idText == null ? null : SocialLink.code(idText);
			}
			tiers.add(new Tier(tier, Math.max(0, number(entry, "merit")), cosmeticId, cosmeticName, oneOf(entry, "state", List.of("claimed", "ready",
				"locked"), "locked")));
		}
		tiers.sort((a, b) -> Integer.compare(a.tier(), b.tier()));
		String code = SocialLink.string(v, "code");
		String link = SocialLink.string(v, "link");
		String invitedBy = text(v, "invitedBy", SocialLink.MAX_NAME);
		return new InviteView(true, code == null ? "" : SocialLink.code(code).toUpperCase(Locale.ROOT), link != null && link.startsWith("https://")
			&& link.length() <= 200 ? SocialLink.clean(link, 200, false) : "", Math.max(0, number(v, "neededSeconds")),
			(int) Math.max(0, Math.min(365, number(v, "claimDays"))), (int) Math.max(0, Math.min(999, number(v, "counted"))), List.copyOf(invited),
			List.copyOf(tiers), bool(v, "canEnterCode"), invitedBy.isEmpty() ? null : invitedBy);
	}

	// ---------- words ----------

	/**
	 * A system line in the contract's words ("Steve added Kai and Noor"): "You" where the player did it ({@code playing}), "you"
	 * where it names them ("Kai added you").
	 */
	public static String systemLine(SystemEvent e, @Nullable String playing) {
		String by = e.by() != null && e.by().equals(playing) ? "You" : e.byName().isEmpty() ? "Someone" : e.byName();
		String names = names(e, playing);
		return switch (e.event()) {
			case "created" -> by + " made the group";
			case "added" -> by + " added " + names;
			case "removed" -> by + " removed " + names;
			case "left" -> by + " left";
			case "renamed" -> e.name() == null || e.name().isEmpty() ? by + " renamed the group" : by + " renamed the group to " + e.name();
			case "icon" -> by + " changed the icon";
			case "admin" -> by + " made " + names + (e.names().size() > 1 ? " admins" : " an admin");
			case "member" -> by + " removed " + names + " as admin";
			case "owner" -> "you".equals(names) ? "You're now the owner" : names + " is now the owner";
			default -> by + " changed the group";
		};
	}

	/** The people a system line names: "Kai", "Kai and Noor", "Kai, Noor and you" (never the subject, so lowercase). */
	static String names(SystemEvent e, @Nullable String playing) {
		List<String> words = new ArrayList<>();
		int n = Math.max(e.names().size(), e.uuids().size());
		for (int i = 0; i < n; i++) {
			String uuid = i < e.uuids().size() ? e.uuids().get(i) : "";
			String name = i < e.names().size() ? e.names().get(i) : "";
			if (!uuid.isEmpty() && uuid.equals(playing)) {
				words.add("you");
			} else if (!name.isEmpty()) {
				words.add(name);
			}
		}
		if (words.isEmpty()) {
			return "someone";
		}
		if (words.size() == 1) {
			return words.get(0);
		}
		return String.join(", ", words.subList(0, words.size() - 1)) + " and " + words.get(words.size() - 1);
	}

	/** A group row's second line: "Alex: gg", "You: Sent a picture", "Steve added Kai" (never a private message's text). */
	public static String preview(Last last, @Nullable String playing) {
		if (last.system() != null) {
			return systemLine(last.system(), playing);
		}
		String what;
		if (last.sensitive()) {
			what = "Sent a private message";
		} else if (!last.body().isEmpty()) {
			what = last.body();
		} else {
			what = fileWords(last.attachment());
		}
		String who = last.mine() ? "You" : last.name().isEmpty() ? "Someone" : last.name();
		return who + ": " + what;
	}

	/** A file's words when it came without text ("Sent a picture"). */
	public static String fileWords(@Nullable String kind) {
		if (kind == null) {
			return "Sent a message";
		}
		return switch (kind) {
			case "image" -> "Sent a picture";
			case "video" -> "Sent a video";
			case "audio" -> "Sent a voice clip";
			default -> "Sent a file";
		};
	}

	/**
	 * Under the player's last message: "Sent" until a member read it, then "Seen by Alex", "Seen by Alex and Kai", "Seen by Alex,
	 * Kai and 2 more", or "Seen by everyone" (the members whose {@code readUpTo} reached it, not the player).
	 */
	public static String seenBy(Group group, long messageId, @Nullable String playing) {
		List<String> names = new ArrayList<>();
		int others = 0;
		for (Member m : group.members()) {
			if (m.uuid().equals(playing)) {
				continue;
			}
			others++;
			if (m.readUpTo() >= messageId) {
				names.add(m.name());
			}
		}
		if (names.isEmpty()) {
			return "Sent";
		}
		if (others > 1 && names.size() == others) {
			return "Seen by everyone";
		}
		if (names.size() == 1) {
			return "Seen by " + names.get(0);
		}
		if (names.size() == 2) {
			return "Seen by " + names.get(0) + " and " + names.get(1);
		}
		return "Seen by " + names.get(0) + ", " + names.get(1) + " and " + (names.size() - 2) + " more";
	}

	/** The badge colour of a group without an icon: the app's hash ({@code hash*31 + char}) of its id, into the palette. */
	public static int colorOf(String id) {
		int hash = 0;
		for (int i = 0; i < id.length(); i++) {
			hash = hash * 31 + id.charAt(i);
		}
		return PALETTE[Math.floorMod(hash, PALETTE.length)];
	}

	/** How full the invite meter is for {@code counted} friends: 0, 1, 3 and 5 at even steps (a third each), at most 1. */
	public static float meterFill(int counted) {
		float c = Math.max(0, counted);
		float fill = c <= 1 ? c / 3F : c <= 3 ? 1 / 3F + (c - 1) / 6F : 2 / 3F + (c - 3) / 6F;
		return Math.min(1, fill);
	}

	/** Minutes a playing friend still needs before they count (at least 1 while they haven't). */
	public static long minutesToGo(long neededSeconds, long playedSeconds) {
		long left = neededSeconds - playedSeconds;
		return left <= 0 ? 0 : (left + 59) / 60;
	}

	/** An invited friend's line: "12 min to go", "Counted", "Same computer as you". */
	public static String invitedLine(Invited invited, long neededSeconds) {
		return switch (invited.state()) {
			case "counted" -> "Counted";
			case "not_counted" -> "same_network".equals(invited.reason()) ? "Same network as you"
				: "same_device".equals(invited.reason()) ? "Same computer as you" : "Didn't count";
			default -> {
				long minutes = minutesToGo(neededSeconds, invited.playedSeconds());
				yield minutes <= 0 ? "Counted soon" : minutes + " min to go";
			}
		};
	}

	/**
	 * The words under one stop of the invite meter: "Claimed", "Ready", or what it gives ("350 Merits", the server's amount; a
	 * cosmetic's name when it gives no Merit). Empty for a stop the server has no tier for.
	 */
	public static String tierLine(@Nullable Tier tier) {
		if (tier == null) {
			return "";
		}
		if ("claimed".equals(tier.state())) {
			return "Claimed";
		}
		if ("ready".equals(tier.state())) {
			return "Ready";
		}
		if (tier.merit() > 0) {
			return tier.merit() + (tier.merit() == 1 ? " Merit" : " Merits");
		}
		return tier.cosmeticName() == null ? "" : tier.cosmeticName();
	}

	/**
	 * The invite card's line: "A reward is ready: claim it in the Flint app", "Next at 3 friends: 350 Merits"
	 * (the server's amounts), or "All invite rewards claimed".
	 */
	public static String inviteStatus(InviteView view) {
		int ready = view.ready();
		if (ready > 0) {
			return ready == 1 ? "A reward is ready: claim it in the Flint app" : ready + " rewards are ready: claim them in the Flint app";
		}
		for (Tier t : view.tiers()) {
			if ("locked".equals(t.state())) {
				StringBuilder out = new StringBuilder("Next at ").append(t.tier()).append(t.tier() == 1 ? " friend" : " friends");
				List<String> gifts = new ArrayList<>();
				if (t.merit() > 0) {
					gifts.add(t.merit() + (t.merit() == 1 ? " Merit" : " Merits"));
				}
				if (t.cosmeticName() != null) {
					gifts.add(t.cosmeticName());
				}
				if (!gifts.isEmpty()) {
					out.append(": ").append(String.join(" + ", gifts));
				}
				return out.toString();
			}
		}
		return view.tiers().isEmpty() ? "Friends count once they've played for a while" : "All invite rewards claimed";
	}

	/** What a groups error code says (the DM words where there are some; unknown codes: "Didn't work"). */
	public static String errorText(@Nullable String code) {
		if (code == null) {
			return "Didn't work. Try again.";
		}
		return switch (code) {
			case "not_found" -> "You're not in this group any more.";
			case "forbidden", "not_allowed" -> "Your role in this group can't do that.";
			case "rate_limited" -> "Slow down a little. Try again in a moment.";
			case "empty" -> "Write something first.";
			case "too_long" -> "Messages can be up to 1,000 characters.";
			case "too_large" -> "Files can be up to 5 MB.";
			case "blocked_type" -> "This file type can't be sent.";
			case "unavailable" -> "Sending files isn't available yet.";
			case "offline" -> "You're offline. Try again.";
			case "account" -> "Flint is using another account than this game. Switch accounts so both match.";
			case "disabled" -> "Groups aren't on yet.";
			case "unreachable" -> "Flint isn't running. Open the Flint app and try again.";
			case "already_claimed" -> "You already claimed this reward.";
			case "locked" -> "Invite more friends to unlock this reward.";
			case "daily_cap_reached" -> "That's all the rewards for today. Try again tomorrow.";
			case "store_account_required" -> "Sign in to the Flint Store in the Flint app to claim rewards.";
			case "too_late" -> "This reward can't be claimed any more.";
			default -> "Didn't work. Try again.";
		};
	}

	// ---------- actions ----------

	/** Writes in {@code group}: the message as stored. The same {@code clientId} on a retry never stores it twice. */
	public static Message send(SocialLink link, String playing, String group, String body, boolean sensitive, String clientId) throws LinkException {
		return sent(link.act(playing, sendAction(group, body, sensitive, clientId)), group);
	}

	static JsonObject sendAction(String group, String body, boolean sensitive, String clientId) {
		JsonObject action = SocialLink.action("groupSend");
		action.addProperty("group", group);
		action.addProperty("body", body);
		action.addProperty("sensitive", sensitive);
		action.addProperty("clientId", clientId);
		return action;
	}

	static Message sent(JsonObject reply, String group) throws LinkException {
		JsonElement value = reply.get("message");
		Message message = value != null && value.isJsonObject() ? readMessage(value.getAsJsonObject(), group) : null;
		if (message == null) {
			throw new LinkException("invalid", false);
		}
		return message;
	}

	/** An older page of {@code group} (before message {@code before}; 0: the latest). */
	public static Page history(SocialLink link, String playing, String group, long before) throws LinkException {
		return page(link.act(playing, historyAction(group, before)), group);
	}

	static JsonObject historyAction(String group, long before) {
		JsonObject action = SocialLink.action("groupHistory");
		action.addProperty("group", group);
		if (before > 0) {
			action.addProperty("before", before);
		}
		return action;
	}

	static Page page(JsonObject reply, String group) {
		return new Page(messages(reply, "messages", group, MAX_PAGE), bool(reply, "complete"));
	}

	/** Marks {@code group} read up to message {@code upTo} (the newest that isn't the player's). */
	public static void read(SocialLink link, String playing, String group, long upTo) throws LinkException {
		JsonObject action = SocialLink.action("groupRead");
		action.addProperty("group", group);
		action.addProperty("upTo", upTo);
		link.act(playing, action);
	}

	/** Sends a file (at most 5 MB) to {@code group}: the app checks it, uploads it in the background and lists it in {@code uploads}. */
	public static SocialLink.Started attach(SocialLink link, String playing, String group, String path, String body, boolean sensitive, String clientId)
		throws LinkException {
		JsonObject action = SocialLink.action("groupAttach");
		action.addProperty("group", group);
		action.addProperty("path", path);
		action.addProperty("body", body);
		action.addProperty("sensitive", sensitive);
		action.addProperty("clientId", clientId);
		JsonObject reply = link.act(playing, action);
		String name = SocialLink.fileName(SocialLink.string(reply, "name"));
		String kind = SocialLink.string(reply, "kind");
		return new SocialLink.Started(name == null ? "file" : name, Math.max(0, number(reply, "size")), kind == null ? "" : SocialLink.code(kind));
	}

	private static volatile @Nullable InviteView qaInvites;

	/** Dev only: invite rewards for QA tours run without a Flint app (an {@code invites} answer as JSON text). Never called in play. */
	public static void sampleInvitesForQa(String answer) {
		qaInvites = readInvites(com.google.gson.JsonParser.parseString(answer).getAsJsonObject());
	}

	/** What {@link #sampleInvitesForQa} set, or null (always, outside QA). */
	public static @Nullable InviteView qaInvites() {
		return qaInvites;
	}

	/** The player's invite rewards; null when the app has none to tell (older). A server with invites off answers "disabled". */
	public static @Nullable InviteView invites(SocialLink link, String playing) throws LinkException {
		return readInvites(link.act(playing, SocialLink.action("invites")));
	}

	/** Claims tier {@code tier} (only when its state is "ready"). */
	public static Redeemed redeem(SocialLink link, String playing, int tier) throws LinkException {
		JsonObject action = SocialLink.action("inviteRedeem");
		action.addProperty("tier", tier);
		return redeemed(link.act(playing, action), tier);
	}

	static Redeemed redeemed(JsonObject reply, int tier) {
		String cosmetic = SocialLink.string(reply, "cosmetic");
		long got = number(reply, "tier");
		return new Redeemed(got > 0 ? (int) got : tier, Math.max(0, number(reply, "merit")), cosmetic == null ? null : SocialLink.clean(cosmetic, 64,
			false));
	}

	// ---------- small readers ----------

	private static String text(JsonObject object, String key, int max) {
		String value = SocialLink.string(object, key);
		return value == null ? "" : SocialLink.clean(value, max, false).strip();
	}

	private static String oneOf(JsonObject object, String key, List<String> allowed, String otherwise) {
		String value = SocialLink.string(object, key);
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

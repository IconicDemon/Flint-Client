package com.flintclient.qa;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

	/**
 * Dev-only QA helpers for the 1.0.9 social screens (Friends, the conversation, Friends settings, Host with friends, the Friends
 * cards), called from tours with {@code call com.flintclient.qa.QaSocial.METHOD}. {@link #fake} gives the game a Friends client
 * whose answers are sample data (made-up players), read by Flint's own parser, so the screens show a full list without a Flint
 * app; {@link #chat} adds a conversation with day groups, a hidden private message and a world invite. Everything goes through
 * reflection: this module doesn't compile against the runtime. Never shipped. The 1.8.9 tour mod has the same class
 * ({@code com.flintclient.qa.legacy.QaSocial}).
 */
public final class QaSocial {
	private static final String SOCIAL = "com.flintclient.client.module.social.";
	private static final String RSHIFT = "com.flintclient.client.control.rshift.";
	/** The friend whose chat {@link #chat} fills (online and in game, the one the invite comes from). */
	static final String CHAT_FRIEND = "Vexa_Builds";
	private static volatile boolean withChat;
	/** The Friends screen {@link #open} showed last (for {@link #tab}). */
	private static Object shown;

	private QaSocial() {
	}

	// ---------- sample data ----------

	static String id(String name) {
		return UUID.nameUUIDFromBytes(("flint-qa-social-" + name).getBytes(StandardCharsets.UTF_8)).toString().replace("-", "");
	}

	private static JsonObject friend(String name, String status, boolean inGame, long lastSeen, boolean pinned, int unread) {
		JsonObject f = new JsonObject();
		f.addProperty("uuid", id(name));
		f.addProperty("name", name);
		f.addProperty("status", status);
		f.addProperty("inGame", inGame);
		f.addProperty("lastSeen", lastSeen);
		f.addProperty("pinned", pinned);
		f.addProperty("unread", unread);
		return f;
	}

	private static JsonObject request(String id, String name, long at) {
		JsonObject r = new JsonObject();
		r.addProperty("id", id);
		r.addProperty("uuid", id(name));
		r.addProperty("name", name);
		r.addProperty("at", at);
		return r;
	}

	private static JsonObject message(long id, String from, String to, String body, boolean sensitive, long at, boolean read) {
		JsonObject m = new JsonObject();
		m.addProperty("id", id);
		m.addProperty("from", from);
		m.addProperty("to", to);
		m.addProperty("body", body);
		m.addProperty("sensitive", sensitive);
		m.addProperty("at", at);
		m.addProperty("read", read);
		return m;
	}

	/** An invite exactly as redesign-109/invite-message.md writes it: a readable first line, the payload on the last. */
	static String inviteBody(String world, String address, String mc, long expiresSeconds) {
		JsonObject p = new JsonObject();
		p.addProperty("kind", "invite");
		p.addProperty("id", "qaSocial7Kd2");
		p.addProperty("world", world);
		p.addProperty("address", address);
		p.addProperty("mc", mc);
		p.addProperty("expires", expiresSeconds);
		p.addProperty("friendsOnly", true);
		String payload = Base64.getUrlEncoder().withoutPadding().encodeToString(p.toString().getBytes(StandardCharsets.UTF_8));
		return "Join my Minecraft world \"" + world + "\" (" + mc + ") on Flint 1.0.9 or newer, or in Multiplayer: " + address + "\nflint:invite:1:"
			+ payload;
	}

	/** The Friends answer the Flint app would give: 9 friends (3 pinned, 3 online, 3 offline), 2 requests in, 1 out. */
	static JsonObject answer(String me, String meName, String mc, boolean chat, String chatWith) {
		long now = System.currentTimeMillis();
		long min = 60_000L;
		long hour = 60 * min;
		long day = 24 * hour;
		JsonObject a = new JsonObject();
		a.addProperty("configured", true);
		a.addProperty("phase", "ready");
		JsonObject m = new JsonObject();
		m.addProperty("uuid", me);
		m.addProperty("name", meName);
		m.addProperty("status", "online");
		m.addProperty("allowRequests", true);
		m.addProperty("lastSeen", "friends");
		m.addProperty("gifts", "everyone");
		a.add("me", m);
		JsonArray friends = new JsonArray();
		friends.add(friend("PixelMarlin", "busy", true, 0, true, 0));
		friends.add(friend("OakenRook", "online", false, 0, true, 2));
		friends.add(friend("Mossy_Tide", "offline", false, now - 28 * day, true, 0));
		friends.add(friend(CHAT_FRIEND, "online", true, 0, false, 0));
		friends.add(friend("Quartzfox", "online", false, 0, false, 0));
		friends.add(friend("EmberLynx", "away", false, 0, false, 0));
		friends.add(friend("SnowyHarbor", "offline", false, now - 2 * hour, false, 0));
		friends.add(friend("Kelpwise", "offline", false, now - 3 * day, false, 0));
		friends.add(friend("Brixton_Owl", "offline", false, now - 36 * day, false, 0));
		a.add("friends", friends);
		JsonArray incoming = new JsonArray();
		incoming.add(request("101", "Fernhollow", now - 2 * hour));
		incoming.add(request("102", "Glintcraft_", now - day - 3 * hour));
		a.add("incoming", incoming);
		JsonArray outgoing = new JsonArray();
		outgoing.add(request("103", "Copperwick", now - 5 * hour));
		a.add("outgoing", outgoing);
		a.add("typing", new JsonArray());
		String them = id(CHAT_FRIEND);
		if (chat && them.equals(chatWith)) {
			JsonObject c = new JsonObject();
			c.addProperty("with", them);
			c.addProperty("loaded", true);
			c.addProperty("more", false);
			JsonArray list = new JsonArray();
			long yesterday = now - day;
			list.add(message(1, them, me, "you on tomorrow?", false, yesterday - 40 * min, true));
			list.add(message(2, me, them, "yeah, after 8", false, yesterday - 38 * min, true));
			list.add(message(3, them, me, "this doubled my fps on the server: modrinth.com/mod/sodium", false, now - 3 * hour, true));
			list.add(message(4, them, me, "Also the new winter map is out. Spawn is on the frozen lake now and the kit room moved to the left side "
				+ "of the cabin, so don't run straight ahead like last time.", false, now - 3 * hour + min, true));
			list.add(message(5, them, me, "my email is steve.builds@example.com", true, now - 2 * hour - 5 * min, true));
			list.add(message(6, me, them, "nice, queue in 5?", false, now - 2 * hour + min, true));
			list.add(message(7, me, them, "or after this round", false, now - 2 * hour + 2 * min, true));
			list.add(message(8, them, me, inviteBody("Survival Island", "abacus-ability.us.e4mc.link", mc, now / 1000 + 2 * 3600 + 40 * 60), false,
				now - 40 * min, true));
			list.add(message(9, me, them, "omw", false, now - 35 * min, false));
			c.add("messages", list);
			a.add("chat", c);
		}
		if (withGroups) {
			addGroups(a, me, meName, chatWith, now);
		}
		return a;
	}

	// ---------- sample groups (1.0.9 group chats; groups-gamelink.md) ----------

	/** The group whose chat {@link #groups} fills when the game opens it (the player is an admin; 2 unread). */
	static final String GROUP_NAME = "Bedwars squad";
	private static volatile boolean withGroups;

	static String groupId(String name) {
		return id("group-" + name);
	}

	private static JsonObject member(String name, String uuid, String role, long readUpTo) {
		JsonObject m = new JsonObject();
		m.addProperty("uuid", uuid);
		m.addProperty("name", name);
		m.addProperty("role", role);
		m.addProperty("readUpTo", readUpTo);
		return m;
	}

	private static JsonObject groupMessage(long id, String group, String from, String fromName, String body, long at) {
		JsonObject m = new JsonObject();
		m.addProperty("id", id);
		m.addProperty("group", group);
		m.addProperty("from", from);
		m.addProperty("fromName", fromName);
		m.addProperty("kind", "text");
		m.addProperty("body", body);
		m.addProperty("sensitive", false);
		m.addProperty("at", at);
		return m;
	}

	/** The player in the sample groups ({@link #addGroups} sets them): a system line naming them says "You". */
	private static String sampleMe = "";
	private static String sampleMeName = "";

	private static JsonObject systemMessage(long id, String group, String event, String byName, String[] names, String newName, long at) {
		JsonObject m = new JsonObject();
		m.addProperty("id", id);
		m.addProperty("group", group);
		m.addProperty("fromName", "");
		m.addProperty("kind", "system");
		m.addProperty("body", "");
		m.addProperty("sensitive", false);
		m.addProperty("at", at);
		JsonObject s = new JsonObject();
		s.addProperty("event", event);
		s.addProperty("by", id(byName));
		s.addProperty("byName", byName);
		JsonArray uuids = new JsonArray();
		JsonArray list = new JsonArray();
		for (String n : names) {
			uuids.add(new com.google.gson.JsonPrimitive(n.equals(sampleMeName) ? sampleMe : id(n)));
			list.add(new com.google.gson.JsonPrimitive(n));
		}
		s.add("uuids", uuids);
		s.add("names", list);
		if (newName != null) {
			s.addProperty("name", newName);
		}
		m.add("system", s);
		return m;
	}

	private static JsonObject last(long id, boolean mine, String name, String body, long at) {
		JsonObject l = new JsonObject();
		l.addProperty("id", id);
		l.addProperty("mine", mine);
		l.addProperty("name", name);
		l.addProperty("kind", "text");
		l.addProperty("body", body);
		l.addProperty("sensitive", false);
		l.addProperty("at", at);
		return l;
	}

	private static JsonObject group(String name, String icon, String role, boolean muted, int unread, JsonObject last, JsonObject... members) {
		JsonObject g = new JsonObject();
		g.addProperty("id", groupId(name));
		g.addProperty("name", name);
		g.addProperty("icon", icon);
		g.addProperty("role", role);
		g.addProperty("muted", muted);
		JsonArray list = new JsonArray();
		for (JsonObject m : members) {
			list.add(m);
		}
		g.add("members", list);
		g.addProperty("unread", unread);
		g.add("last", last);
		return g;
	}

	/**
	 * The answer's {@code groups} (3: an emoji one with unread messages, one coloured from its id, a muted one whose last line is a
	 * rename) and, when the game asks about {@link #GROUP_NAME}, its {@code groupChat}: day groups, system lines, runs from three
	 * members, the player's own messages with "Seen by".
	 */
	static void addGroups(JsonObject a, String me, String meName, String chatWith, long now) {
		sampleMe = me;
		sampleMeName = meName;
		long min = 60_000L;
		long day = 24 * 60 * min;
		String squad = groupId(GROUP_NAME);
		JsonArray groups = new JsonArray();
		groups.add(group(GROUP_NAME, "\uD83D\uDD25", "admin", false, 2, last(12, false, "PixelMarlin", "gg, that last bed was clutch", now - 3 * min),
			member(CHAT_FRIEND, id(CHAT_FRIEND), "owner", 12), member(meName, me, "admin", 10), member("PixelMarlin", id("PixelMarlin"), "member", 12),
			member("OakenRook", id("OakenRook"), "member", 9)));
		groups.add(group("Build team", "", "member", false, 0, last(31, true, meName, "pushed the new spawn, have a look", now - 2 * 60 * min),
			member("Quartzfox", id("Quartzfox"), "owner", 31), member(meName, me, "member", 31), member("EmberLynx", id("EmberLynx"), "admin", 30),
			member("Kelpwise", id("Kelpwise"), "member", 31), member("SnowyHarbor", id("SnowyHarbor"), "member", 28)));
		JsonObject renamed = last(44, false, "Quartzfox", "", now - day - 5 * 60 * min);
		renamed.addProperty("kind", "system");
		JsonObject event = new JsonObject();
		event.addProperty("event", "renamed");
		event.addProperty("by", id("Quartzfox"));
		event.addProperty("byName", "Quartzfox");
		event.add("uuids", new JsonArray());
		event.add("names", new JsonArray());
		event.addProperty("name", "Snow Fort");
		renamed.add("system", event);
		groups.add(group("Snow Fort", "color:#3e63dd", "member", true, 3, renamed, member("Quartzfox", id("Quartzfox"), "owner", 44),
			member(meName, me, "member", 41), member("Mossy_Tide", id("Mossy_Tide"), "member", 44)));
		// A long name and a 16-letter member, for the list's and the header's longest case.
		groups.add(group("Saturday survival crew, late night builders", "", "member", false, 1, last(7, false, "Glintcraft_Owlet",
			"anyone up for the nether trip after the server restart tonight?", now - 26 * 60 * min), member("Glintcraft_Owlet", id("Glintcraft_Owlet"),
			"owner", 7), member(meName, me, "member", 6), member("Brixton_Owl", id("Brixton_Owl"), "member", 7)));
		a.add("groups", groups);
		if (squad.equals(chatWith)) {
			JsonObject c = new JsonObject();
			c.addProperty("group", squad);
			c.addProperty("loaded", true);
			c.addProperty("more", false);
			JsonArray list = new JsonArray();
			long yesterday = now - day;
			list.add(systemMessage(1, squad, "created", CHAT_FRIEND, new String[0], null, yesterday - 70 * min));
			list.add(systemMessage(2, squad, "added", CHAT_FRIEND, new String[] {meName, "PixelMarlin", "OakenRook"}, null, yesterday - 69 * min));
			list.add(groupMessage(3, squad, id("PixelMarlin"), "PixelMarlin", "who's on tonight?", yesterday - 60 * min));
			list.add(groupMessage(4, squad, id(CHAT_FRIEND), CHAT_FRIEND, "me, after 8", yesterday - 58 * min));
			list.add(groupMessage(5, squad, me, meName, "same", yesterday - 57 * min));
			list.add(systemMessage(6, squad, "renamed", CHAT_FRIEND, new String[0], GROUP_NAME, now - 50 * min));
			list.add(groupMessage(7, squad, id("OakenRook"), "OakenRook", "new map just dropped \uD83C\uDF89", now - 40 * min));
			list.add(groupMessage(8, squad, id("OakenRook"), "OakenRook", "spawn is on the frozen lake now", now - 39 * min));
			list.add(groupMessage(9, squad, me, meName, "queue in 5?", now - 12 * min));
			list.add(groupMessage(10, squad, me, meName, "bring pearls this time", now - 11 * min));
			list.add(groupMessage(11, squad, id(CHAT_FRIEND), CHAT_FRIEND, "omw", now - 6 * min));
			list.add(groupMessage(12, squad, id("PixelMarlin"), "PixelMarlin", "gg, that last bed was clutch", now - 3 * min));
			c.add("messages", list);
			a.add("groupChat", c);
		}
	}

	/**
	 * Turns on sample group chats in the answers (call before {@link #fake}) and sample invite rewards on the Social home (2 of 5
	 * counted, one friend still playing toward it), at the owner's amounts (100, 350 + Ember Trail Cape, 550 Merit).
	 */
	public static String groups() throws ReflectiveOperationException {
		withGroups = true;
		sampleInvites(false);
		return "sample groups and invites on";
	}

	/**
	 * The invite sample a moment later, as the app's live signal would bring it: Kelpwise has played long enough and counts
	 * (3 of 5), and the 3-friend reward is ready to claim in the app. The card's meter glides there.
	 */
	public static String inviteCounted() throws ReflectiveOperationException {
		sampleInvites(true);
		return "Kelpwise counted: 3 friends";
	}

	private static void sampleInvites(boolean third) throws ReflectiveOperationException {
		JsonObject v = new JsonObject();
		v.addProperty("enabled", true);
		v.addProperty("code", "K7QF2MZP");
		v.addProperty("link", "https://flintclient.com/invite/K7QF2MZP");
		v.addProperty("neededSeconds", 3600);
		v.addProperty("claimDays", 7);
		v.addProperty("counted", third ? 3 : 2);
		JsonArray invited = new JsonArray();
		String[][] people = {{"Quartzfox", "counted", "3600"}, {"EmberLynx", "counted", "3900"},
			{"Kelpwise", third ? "counted" : "playing", third ? "3600" : "1260"}};
		for (String[] p : people) {
			JsonObject i = new JsonObject();
			i.addProperty("uuid", id(p[0]));
			i.addProperty("name", p[0]);
			i.addProperty("at", System.currentTimeMillis() - 86_400_000L);
			i.addProperty("state", p[1]);
			i.addProperty("playedSeconds", Long.parseLong(p[2]));
			invited.add(i);
		}
		v.add("invited", invited);
		JsonArray tiers = new JsonArray();
		Object[][] steps = {{1, 100, null, "claimed"}, {3, 350, "Ember Trail Cape", third ? "ready" : "locked"}, {5, 550, null, "locked"}};
		for (Object[] s : steps) {
			JsonObject t = new JsonObject();
			t.addProperty("tier", (Integer) s[0]);
			t.addProperty("merit", (Integer) s[1]);
			if (s[2] != null) {
				JsonObject cosmetic = new JsonObject();
				cosmetic.addProperty("id", "qa-ember-trail-cape");
				cosmetic.addProperty("name", (String) s[2]);
				t.add("cosmetic", cosmetic);
			}
			t.addProperty("state", (String) s[3]);
			tiers.add(t);
		}
		v.add("tiers", tiers);
		v.addProperty("canEnterCode", false);
		JsonObject answer = new JsonObject();
		answer.addProperty("ok", true);
		answer.add("invites", v);
		Class.forName(SOCIAL + "GroupsLink").getMethod("sampleInvitesForQa", String.class).invoke(null, answer.toString());
	}

	// ---------- the client ----------

	private static String playing() {
		try {
			Object id = Class.forName(RSHIFT + "FlintFriendsScreen").getMethod("playing").invoke(null);
			return id == null ? id("FlintTester") : id.toString();
		} catch (ReflectiveOperationException | RuntimeException e) {
			return id("FlintTester");
		}
	}

	private static String mc() {
		try {
			return String.valueOf(Class.forName("com.flintclient.client.platform.MenuHost").getMethod("minecraftVersion").invoke(null));
		} catch (ReflectiveOperationException | RuntimeException e) {
			return "26.4";
		}
	}

	/**
	 * QA: the sample friends' faces from the local skins mock ({@code -Dflint.qa.skinsHost=http://127.0.0.1:PORT}, made-up looks
	 * for made-up friends, never a real player's). The game's profile lookups go to Mojang and its texture check allows only
	 * Mojang's addresses, so the game's session service is wrapped (on the lines whose services are a {@code Services} record,
	 * 26.x): profile lookups ask the mock, the mock's textures are unpacked as they are, everything else goes to the game's own
	 * service. All by reflection, so the older lines this source builds for still compile (there it does nothing).
	 */
	private static void mockSkins() {
		String host = System.getProperty("flint.qa.skinsHost", "");
		if (host.isEmpty() || skinsMocked) {
			return;
		}
		skinsMocked = true;
		try {
			Class<?> sessionType = Class.forName("com.mojang.authlib.minecraft.SessionService");
			net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
			Object services = mc.getClass().getMethod("services").invoke(mc);
			java.lang.reflect.RecordComponent[] parts = services.getClass().getRecordComponents();
			Object[] values = new Object[parts.length];
			Class<?>[] types = new Class<?>[parts.length];
			for (int i = 0; i < parts.length; i++) {
				types[i] = parts[i].getType();
				values[i] = parts[i].getAccessor().invoke(services);
				if (types[i] == sessionType) {
					values[i] = mockSession(sessionType, values[i], host);
				}
			}
			Object wrapped = services.getClass().getDeclaredConstructor(types).newInstance(values);
			java.util.Set<Object> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
			int swapped = swap(mc, services, wrapped, 0, seen);
			swapped += swap(mc.getClass().getMethod("getSkinManager").invoke(mc), services, wrapped, 0, seen);
			com.flintclient.qa.FlintQa.log("skins mock " + host + ": the game's services swapped in " + swapped + " places");
		} catch (ReflectiveOperationException | RuntimeException e) {
			com.flintclient.qa.FlintQa.log("skins mock not set up: " + e);
		}
	}

	private static boolean skinsMocked;

	/** Replaces every field holding {@code old} in {@code at} and the objects it holds (three levels, Flint's and the game's). */
	private static int swap(Object at, Object old, Object now, int depth, java.util.Set<Object> seen) {
		if (at == null || depth > 3 || !seen.add(at) || at.getClass().getName().startsWith("java.")) {
			return 0;
		}
		int swapped = 0;
		for (Class<?> c = at.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
			for (java.lang.reflect.Field field : c.getDeclaredFields()) {
				if (java.lang.reflect.Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) {
					continue;
				}
				try {
					field.setAccessible(true);
					Object value = field.get(at);
					if (value == old) {
						field.set(at, now);
						swapped++;
					} else if (value != null) {
						swapped += swap(value, old, now, depth + 1, seen);
					}
				} catch (ReflectiveOperationException | RuntimeException e) {
					// A field the QA mod may not touch (a JDK class's): not where the services are.
				}
			}
		}
		return swapped;
	}

	private static Object mockSession(Class<?> sessionType, Object real, String host) {
		InvocationHandler handler = (proxy, method, args) -> {
			try {
				if (method.getName().equals("fetchProfile") && args != null && args[0] instanceof UUID id) {
					Object found = mockProfile(host, id);
					if (found != null) {
						return found;
					}
				}
				if (method.getName().equals("unpackTextures") && args != null && args[0] != null) {
					String value = (String) args[0].getClass().getMethod("value").invoke(args[0]);
					JsonObject payload = com.google.gson.JsonParser.parseString(new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8))
						.getAsJsonObject();
					JsonObject skin = payload.getAsJsonObject("textures").getAsJsonObject("SKIN");
					if (skin != null && skin.get("url").getAsString().startsWith(host)) {
						Class<?> texture = Class.forName("com.mojang.authlib.minecraft.MinecraftProfileTexture");
						Class<?> textures = Class.forName("com.mojang.authlib.minecraft.MinecraftProfileTextures");
						Class<?> state = Class.forName("com.mojang.authlib.SignatureState");
						Object one = texture.getConstructor(String.class, java.util.Map.class).newInstance(skin.get("url").getAsString(), java.util.Map.of());
						return textures.getConstructor(texture, texture, texture, state).newInstance(one, null, null, state.getField("UNSIGNED").get(null));
					}
				}
				if (method.isDefault()) {
					return InvocationHandler.invokeDefault(proxy, method, args);
				}
				return method.invoke(real, args);
			} catch (java.lang.reflect.InvocationTargetException e) {
				throw e.getCause();
			}
		};
		return Proxy.newProxyInstance(sessionType.getClassLoader(), new Class<?>[] {sessionType}, handler);
	}

	/** The mock's answer for {@code id} as the game's ProfileResult, or null (then the game's own lookup). */
	private static Object mockProfile(String host, UUID id) throws Exception {
		java.net.HttpURLConnection http = (java.net.HttpURLConnection) java.net.URI.create(host + "/session/minecraft/profile/" + id.toString().replace("-", ""))
			.toURL().openConnection();
		http.setConnectTimeout(2000);
		http.setReadTimeout(4000);
		if (http.getResponseCode() != 200) {
			return null;
		}
		String body;
		try (java.io.InputStream in = http.getInputStream()) {
			body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		JsonObject answer = com.google.gson.JsonParser.parseString(body).getAsJsonObject();
		Class<?> property = Class.forName("com.mojang.authlib.properties.Property");
		com.google.common.collect.ImmutableMultimap.Builder<String, Object> map = com.google.common.collect.ImmutableMultimap.builder();
		for (com.google.gson.JsonElement p : answer.getAsJsonArray("properties")) {
			JsonObject one = p.getAsJsonObject();
			String name = one.get("name").getAsString();
			map.put(name, property.getConstructor(String.class, String.class).newInstance(name, one.get("value").getAsString()));
		}
		Class<?> propertyMap = Class.forName("com.mojang.authlib.properties.PropertyMap");
		Class<?> profileType = Class.forName("com.mojang.authlib.GameProfile");
		Object profile = profileType.getConstructor(UUID.class, String.class, propertyMap)
			.newInstance(id, answer.get("name").getAsString(), propertyMap.getConstructor(com.google.common.collect.Multimap.class).newInstance(map.build()));
		return Class.forName("com.mojang.authlib.services.ProfileResult").getConstructor(profileType).newInstance(profile);
	}

	/** Gives the game a Friends client with the sample answers (the next Friends screen opened shows them). */
	public static String fake() throws ReflectiveOperationException {
		mockSkins();
		Class<?> client = Class.forName(SOCIAL + "FriendsClient");
		Class<?> source = Class.forName(SOCIAL + "FriendsClient$Source");
		Class<?> link = Class.forName(SOCIAL + "SocialLink");
		Method read = link.getDeclaredMethod("readFriends", JsonObject.class, String.class);
		read.setAccessible(true);
		String version = mc();
		InvocationHandler handler = (proxy, method, args) -> {
			if (method.getDeclaringClass() == Object.class) {
				return switch (method.getName()) {
					case "hashCode" -> System.identityHashCode(proxy);
					case "equals" -> proxy == args[0];
					default -> "QaSocial.Source";
				};
			}
			if (method.getParameterCount() == 2) {
				String who = (String) args[0];
				String chatWith = (String) args[1];
				return read.invoke(null, answer(who, "RowanAsh", version, withChat, chatWith == null ? "" : chatWith), chatWith);
			}
			// The held form: answered at once (revision -1), as a source that can't hold.
			return InvocationHandler.invokeDefault(proxy, method, args);
		};
		Object src = Proxy.newProxyInstance(client.getClassLoader(), new Class<?>[] {source}, handler);
		Constructor<?> make = client.getConstructor(source, Executor.class, LongSupplier.class, Supplier.class);
		// One worker thread, as the game's own client has: a send that fails (no Flint app) never holds the render thread up.
		Executor worker = Executors.newSingleThreadExecutor(r -> {
			Thread thread = new Thread(r, "Flint QA sample Friends");
			thread.setDaemon(true);
			return thread;
		});
		LongSupplier clock = System::currentTimeMillis;
		Supplier<String> who = QaSocial::playing;
		Object made = make.newInstance(src, worker, clock, who);
		client.getMethod("installForQa", client).invoke(null, made);
		return "sample Friends installed (chat " + withChat + ", Minecraft " + version + ")";
	}

	/** The sample answers carry a conversation with {@value #CHAT_FRIEND} (day groups, a hidden private message, an invite). */
	public static String chat() {
		withChat = true;
		return "chat with " + CHAT_FRIEND + " on";
	}

	/** Opens the Friends screen over the screen shown now (or the game). */
	public static String open() throws ReflectiveOperationException {
		Object screen = Class.forName(RSHIFT + "FlintFriendsScreen").getMethod("friends", Object.class).invoke(null, (Object) null);
		Class.forName("com.flintclient.client.platform.MenuHost").getMethod("show", Object.class).invoke(null, screen);
		shown = screen;
		return "Friends opened";
	}

	/**
	 * Picks the tab labelled {@code label} (Friends or Requests) on the Friends screen {@link #open} showed last, as a click on it
	 * would. The kit's tabs carry no accessible name of their own, so click-node can't reach them.
	 */
	public static String tab(String label) throws ReflectiveOperationException {
		Class<?> kit = Class.forName("com.flintclient.client.ui.kit.KitScreen");
		if (!kit.isInstance(shown)) {
			throw new IllegalStateException("no Friends screen shown");
		}
		Class<?> node = Class.forName("com.flintclient.client.ui.kit.Node");
		Class<?> tabs = Class.forName("com.flintclient.client.ui.kit.ds.DsTabs");
		Object hit = tabNamed(kit.getMethod("inputRoot").invoke(shown), node, tabs, label.toLowerCase(Locale.ROOT) + ",");
		if (hit == null) {
			throw new IllegalStateException("no tab " + label);
		}
		node.getMethod("activate").invoke(hit);
		return "tab " + label;
	}

	/** The shown tab whose narration ("Requests, tab 2 of 2") starts with {@code wanted}, under {@code at}; null when none. */
	private static Object tabNamed(Object at, Class<?> node, Class<?> tabs, String wanted) throws ReflectiveOperationException {
		if (!(boolean) node.getMethod("visible").invoke(at)) {
			return null;
		}
		int count = (int) node.getMethod("childCount").invoke(at);
		for (int i = 0; i < count; i++) {
			Object child = node.getMethod("child", int.class).invoke(at, i);
			if (tabs.isInstance(at)) {
				String said = String.valueOf(node.getMethod("narration").invoke(child)).toLowerCase(Locale.ROOT);
				if (said.startsWith(wanted)) {
					return child;
				}
			} else {
				Object hit = tabNamed(child, node, tabs, wanted);
				if (hit != null) {
					return hit;
				}
			}
		}
		return null;
	}

	/**
	 * Sending files as with a Flint app that takes them: a game link that answers every call at once (an upload "started", nothing
	 * really sent) and the screenshots listed from {@code folder}, so the paperclip, the screenshot list and a sending upload show.
	 */
	public static String files(String folder) throws ReflectiveOperationException {
		Class<?> files = Class.forName(SOCIAL + "chat.ChatFiles");
		Class<?> link = Class.forName(SOCIAL + "chat.ChatFiles$Link");
		InvocationHandler handler = (proxy, method, args) -> {
			if (method.getDeclaringClass() == Object.class) {
				return switch (method.getName()) {
					case "hashCode" -> System.identityHashCode(proxy);
					case "equals" -> proxy == args[0];
					default -> "QaSocial.Files";
				};
			}
			return null;
		};
		Object answers = Proxy.newProxyInstance(files.getClassLoader(), new Class<?>[] {link}, handler);
		Executor worker = Executors.newSingleThreadExecutor(r -> {
			Thread thread = new Thread(r, "Flint QA sample files");
			thread.setDaemon(true);
			return thread;
		});
		LongSupplier clock = System::currentTimeMillis;
		Object made = files.getConstructor(link, Executor.class, Executor.class, LongSupplier.class).newInstance(answers, worker, worker, clock);
		java.lang.reflect.Field shared = files.getDeclaredField("shared");
		shared.setAccessible(true);
		shared.set(null, made);
		Class.forName(SOCIAL + "chat.Screenshots").getMethod("useFolder", java.nio.file.Path.class).invoke(null, java.nio.file.Path.of(folder));
		return "sample files on (screenshots from " + folder + ")";
	}

	/** Opens Host with friends (its first state; a world must be open for it to offer hosting). */
	public static String host() throws ReflectiveOperationException {
		Object screen = Class.forName(RSHIFT + "FlintHostScreen").getConstructor(Object.class).newInstance((Object) null);
		Class.forName("com.flintclient.client.platform.MenuHost").getMethod("show", Object.class).invoke(null, screen);
		return "Host with friends opened";
	}

	/**
	 * The Flint look everywhere, through the real setting (as a pick on the Theme page): {@code icecream}, {@code ember} (Flint's
	 * own dark), or any id the app uses.
	 */
	public static String theme(String id) throws ReflectiveOperationException {
		Class<?> lookType = Class.forName("com.flintclient.client.control.model.MenuTheme$Look");
		Object look = lookType.getMethod("forLauncher", String.class).invoke(null, id);
		if (look == null) {
			return "no look " + id;
		}
		Object settings = Class.forName("com.flintclient.client.control.ControlState").getMethod("settings").invoke(null);
		Object theme = settings.getClass().getMethod("menuTheme").invoke(settings);
		Object next = theme.getClass().getMethod("withLook", lookType).invoke(theme, look);
		settings.getClass().getMethod("setMenuTheme", next.getClass()).invoke(settings, next);
		Class.forName("com.flintclient.client.control.ThemeSync").getMethod("chosenInGame", lookType).invoke(null, look);
		return "look " + look;
	}

	/** A Friends card (a friend request, with the notify cue if Sounds for friends is on) and a plain, silent notice. */
	public static String notices() throws ReflectiveOperationException {
		Class<?> notice = Class.forName(SOCIAL + "FriendsClient$Notice");
		Class<?> kind = Class.forName(SOCIAL + "FriendsClient$Notice$Kind");
		Object request = kind.getField("REQUEST").get(null);
		Object card = notice.getMethod("of", kind, String.class, String.class, int.class).invoke(null, request, "Fernhollow", id("Fernhollow"), 1);
		Class<?> toast = Class.forName("com.flintclient.client.control.platform.Mc263NoticeToast");
		toast.getMethod("showCard", notice).invoke(null, card);
		toast.getMethod("show", String.class).invoke(null, "Address copied");
		return "a request card and a plain notice";
	}

	/** A group's card: new messages in {@link #GROUP_NAME} (the group's name over who wrote; never the text). */
	public static String groupNotice() throws ReflectiveOperationException {
		Class<?> notice = Class.forName(SOCIAL + "FriendsClient$Notice");
		Object card = notice.getMethod("group", String.class, String.class, String.class, String.class, int.class).invoke(null, groupId(GROUP_NAME),
			GROUP_NAME, id("PixelMarlin"), "PixelMarlin", 2);
		Class.forName("com.flintclient.client.control.platform.Mc263NoticeToast").getMethod("showCard", notice).invoke(null, card);
		return "a group card";
	}

	/** Picture 78's other notices: an error notice (it takes the plain one's place) and the menu hint. */
	public static String errorNotice() throws ReflectiveOperationException {
		Class.forName("com.flintclient.client.control.platform.Mc263NoticeToast").getMethod("show", String.class).invoke(null, "Zoom turned off · It ran into a problem");
		Class.forName("com.flintclient.client.control.platform.Mc263HintToast").getMethod("show", String.class).invoke(null, "Right Shift");
		return "an error notice and the menu hint";
	}

	/**
	 * One of Minecraft's own toasts (a system toast, 160 units wide), so a tour can show Flint's card in the same column beside it
	 * (owner rules 12 and 18). By Minecraft's own names (26.x runs unobfuscated); elsewhere it says it can't.
	 */
	public static String vanillaToast() {
		try {
			Class<?> mcType = Class.forName("net.minecraft.client.Minecraft");
			Object mc = mcType.getMethod("getInstance").invoke(null);
			Object gui = mcType.getField("gui").get(mc);
			Object toasts = gui.getClass().getMethod("toastManager").invoke(gui);
			Class<?> system = Class.forName("net.minecraft.client.gui.components.toasts.SystemToast");
			Class<?> ids = Class.forName("net.minecraft.client.gui.components.toasts.SystemToast$SystemToastId");
			Object id = ids.getField("PERIODIC_NOTIFICATION").get(null);
			Class<?> component = Class.forName("net.minecraft.network.chat.Component");
			Method literal = component.getMethod("literal", String.class);
			Object title = literal.invoke(null, "Game saved");
			Object body = literal.invoke(null, "A vanilla toast");
			for (Method m : system.getMethods()) {
				if ((m.getName().equals("addOrUpdate") || m.getName().equals("add")) && m.getParameterCount() == 4
					&& m.getParameterTypes()[1] == ids) {
					m.invoke(null, toasts, id, title, body);
					return "a vanilla system toast";
				}
			}
			return "no SystemToast.add on this Minecraft";
		} catch (ReflectiveOperationException | RuntimeException e) {
			return "vanilla toast unavailable: " + e;
		}
	}

	/** The state a Flint card's panel depends on (theme colours, glass, the silent flag, the mask atlas, the shared canvas). */
	public static String diag() {
		StringBuilder out = new StringBuilder();
		try {
			Class<?> theme = Class.forName("com.flintclient.client.ui.kit.ds.DsTheme");
			for (String f : new String[] {"SURFACE_2", "LINE", "TEXT", "TEXT_2"}) {
				out.append(f).append('=').append(Integer.toHexString(theme.getField(f).getInt(null))).append(' ');
			}
			out.append("glass=").append(theme.getMethod("glassDrawing").invoke(null)).append(' ');
			Class<?> frame = Class.forName("com.flintclient.client.platform.Frame");
			out.append("silent=").append(frame.getMethod("silent").invoke(null)).append(' ');
			Class<?> atlasType = Class.forName("com.flintclient.client.render.MaskAtlas");
			Object atlas = atlasType.getMethod("get").invoke(null);
			for (String f : new String[] {"current", "texture", "batching", "framing", "scale", "deferring", "generation", "version"}) {
				var field = atlasType.getDeclaredField(f);
				field.setAccessible(true);
				Object v = field.get(atlas);
				out.append("atlas.").append(f).append('=').append(v == null ? "null" : v instanceof Number || v instanceof Boolean ? v : v.getClass().getSimpleName() + "@" + Integer.toHexString(System.identityHashCode(v))).append(' ');
			}
			for (String f : new String[] {"retired", "prepared"}) {
				var field = atlasType.getDeclaredField(f);
				field.setAccessible(true);
				Object v = field.get(atlas);
				out.append("atlas.").append(f).append('=').append(v instanceof java.util.Collection<?> c ? c.size() : v instanceof java.util.Map<?, ?> m ? m.size() : v).append(' ');
			}
			Class<?> canvasType = Class.forName("com.flintclient.client.render.Canvas");
			var shared = canvasType.getDeclaredField("SHARED");
			shared.setAccessible(true);
			Object canvas = shared.get(null);
			for (String f : new String[] {"depth", "opacity", "clips", "fadeDepth", "layerDepth", "offsetDepth"}) {
				try {
					var field = canvasType.getDeclaredField(f);
					field.setAccessible(true);
					out.append("canvas.").append(f).append('=').append(field.get(canvas)).append(' ');
				} catch (NoSuchFieldException missing) {
					out.append("canvas.").append(f).append("=? ");
				}
			}
		} catch (ReflectiveOperationException | RuntimeException e) {
			out.append(" diag failed: ").append(e);
		}
		return out.toString();
	}
}

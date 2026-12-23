package com.flintclient.client.control.rshift;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.jspecify.annotations.Nullable;

/**
 * A Flint world invite inside a friend chat message (contract: redesign-109/invite-message.md, version 1): the body's last line
 * is {@code flint:invite:1:<base64url JSON>}. A body that doesn't decode, or any field that fails the contract's checks, is not
 * an invite: the message then shows as plain text. Platform-free and pure.
 */
record ChatInvite(String kind, String id, String world, String address, String mc, long expires, boolean friendsOnly) {
	static final String PREFIX = "flint:invite:1:";
	private static final java.util.regex.Pattern ID = java.util.regex.Pattern.compile("[A-Za-z0-9_-]{8,64}");
	private static final java.util.regex.Pattern ADDRESS = java.util.regex.Pattern.compile("[a-z0-9.-]{1,253}(:[0-9]{1,5})?");
	private static final java.util.regex.Pattern MC = java.util.regex.Pattern.compile("[0-9]+(\\.[0-9]+){1,2}");

	/** The invite in {@code body}, or null when it has none (or a broken one). */
	@SuppressWarnings("deprecation") // JsonParser#parse: the only form Minecraft 1.8.9's Gson has.
	static @Nullable ChatInvite parse(@Nullable String body) {
		if (body == null) {
			return null;
		}
		int nl = body.lastIndexOf('\n');
		String last = (nl < 0 ? body : body.substring(nl + 1)).trim();
		if (!last.startsWith(PREFIX)) {
			return null;
		}
		try {
			byte[] raw = Base64.getUrlDecoder().decode(last.substring(PREFIX.length()));
			JsonElement parsed = new JsonParser().parse(new String(raw, StandardCharsets.UTF_8));
			if (parsed == null || !parsed.isJsonObject()) {
				return null;
			}
			JsonObject o = parsed.getAsJsonObject();
			String kind = string(o, "kind");
			String id = string(o, "id");
			if (kind == null || id == null || !ID.matcher(id).matches() || !"invite".equals(kind) && !"closed".equals(kind)) {
				return null;
			}
			if ("closed".equals(kind)) {
				return new ChatInvite(kind, id, "", "", "", 0, false);
			}
			String world = clean(string(o, "world"));
			String address = string(o, "address");
			String mc = string(o, "mc");
			JsonPrimitive expires = primitive(o, "expires");
			JsonPrimitive friendsOnly = primitive(o, "friendsOnly");
			if (world == null || world.isEmpty() || world.length() > 48 || address == null || !validAddress(address) || mc == null
				|| !MC.matcher(mc).matches() || expires == null || !expires.isNumber() || friendsOnly == null || !friendsOnly.isBoolean()) {
				return null;
			}
			return new ChatInvite(kind, id, world, address, mc, expires.getAsLong(), friendsOnly.getAsBoolean());
		} catch (RuntimeException broken) {
			return null;
		}
	}

	/** Open: an invite that hasn't expired ({@code expires} is in seconds). A later "closed" is checked by the chat. */
	boolean openAt(long nowMillis) {
		return "invite".equals(kind) && expires * 1000L > nowMillis;
	}

	boolean closing() {
		return "closed".equals(kind);
	}

	/** "2 hr 40 min", "1 hr", "12 min", "under a minute": how long the world stays open. */
	static String remaining(long expiresSeconds, long nowMillis) {
		long minutes = (expiresSeconds * 1000L - nowMillis) / 60_000L;
		if (minutes < 1) {
			return "under a minute";
		}
		long hours = minutes / 60;
		long rest = minutes % 60;
		if (hours == 0) {
			return rest + " min";
		}
		return rest == 0 ? hours + " hr" : hours + " hr " + rest + " min";
	}

	static boolean validAddress(String address) {
		if (!ADDRESS.matcher(address).matches()) {
			return false;
		}
		int colon = address.indexOf(':');
		if (colon < 0) {
			return true;
		}
		int port = Integer.parseInt(address.substring(colon + 1));
		return port >= 1 && port <= 65535;
	}

	private static @Nullable String string(JsonObject o, String key) {
		JsonPrimitive p = primitive(o, key);
		return p != null && p.isString() ? p.getAsString() : null;
	}

	private static @Nullable JsonPrimitive primitive(JsonObject o, String key) {
		JsonElement e = o.get(key);
		return e != null && e.isJsonPrimitive() ? e.getAsJsonPrimitive() : null;
	}

	/** The world's name as plain text: no colour codes, no control characters. */
	private static @Nullable String clean(@Nullable String text) {
		if (text == null) {
			return null;
		}
		StringBuilder out = new StringBuilder(text.length());
		for (int i = 0; i < text.length(); i++) {
			char ch = text.charAt(i);
			if (ch == '\u00a7') {
				i++;
			} else if (ch >= 0x20 && ch != 0x7f) {
				out.append(ch);
			}
		}
		return out.toString().trim();
	}
}

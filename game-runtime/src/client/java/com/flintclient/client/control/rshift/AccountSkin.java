package com.flintclient.client.control.rshift;

import com.flintclient.client.control.feature.CapePng;
import com.flintclient.client.platform.Texture;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * The account's own skin, as pixels the Store's still renders can wear (owner 12-20: every picture of an item is the player's
 * own skin wearing it, never a grey figure): read once per account from its public profile, the way the game itself reads it
 * (the session server's profile, then the skin's texture), off the render thread, on every Minecraft line alike. The session
 * server is the game's own ({@code minecraft.api.session.host}, Mojang's by default); a skin comes only from Mojang's texture
 * host, or from that same session host where the game was pointed elsewhere. A legacy 64 × 32 skin is widened to 64 × 64 as
 * Minecraft does. Nothing is written anywhere.
 */
final class AccountSkin {
	/** How long the Store waits for the skin before it shows its pictures without it. */
	static final long WAIT_NANOS = 4_000_000_000L;
	private static final int MAX_PROFILE = 64 * 1024;
	private static final int MAX_PNG = 512 * 1024;
	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6))
		.followRedirects(HttpClient.Redirect.NEVER).build();

	private static volatile @Nullable String account;
	private static long askedAt;
	private static volatile boolean done;
	private static volatile int @Nullable [] pixels;
	private static volatile boolean slim;
	/** Bumped each time the skin changes (the still renders' keys carry it). */
	private static volatile int version;
	private static @Nullable Texture texture;
	private static int textureVersion = -1;

	private AccountSkin() {
	}

	/** Reads {@code playing}'s skin (32 hex), once per account; again with {@code again} (a skin was just applied). Render thread. */
	static void ask(@Nullable String playing, boolean again) {
		// The cheap check first (this runs every frame the Store paints): the same account, nothing to do.
		if (playing == null || !again && playing.equals(account) || !hex32(playing)) {
			return;
		}
		boolean other = !playing.equals(account);
		account = playing;
		askedAt = System.nanoTime();
		if (other) {
			done = false;
			pixels = null;
			version++;
		}
		String who = playing;
		Thread t = new Thread(() -> fetch(who), "Flint account skin");
		t.setDaemon(true);
		t.start();
	}

	/** Whether {@code s} is 32 lowercase hex digits (an undashed UUID), without a regular expression. */
	static boolean hex32(String s) {
		if (s.length() != 32) {
			return false;
		}
		for (int i = 0; i < 32; i++) {
			char ch = s.charAt(i);
			if (!(ch >= '0' && ch <= '9' || ch >= 'a' && ch <= 'f')) {
				return false;
			}
		}
		return true;
	}

	/** Whether the Store should still wait for the skin (asked, not here, not failed, under {@link #WAIT_NANOS}). */
	static boolean waiting() {
		return account != null && !done && System.nanoTime() - askedAt < WAIT_NANOS;
	}

	/** The skin's 64 × 64 pixels, or null (not read yet, or the account has none). */
	static int @Nullable [] pixels() {
		return pixels;
	}

	static boolean slim() {
		return slim;
	}

	static int version() {
		return version;
	}

	/** The skin as a texture for the live player, or null (then the game's own skin is drawn). Render thread. */
	static @Nullable Texture texture() {
		int[] px = pixels;
		if (px == null) {
			return null;
		}
		int v = version;
		Texture t = texture;
		if (t == null || textureVersion != v) {
			if (t != null) {
				t.release();
			}
			t = Texture.upload("account/skin", 64, 64, px, false);
			texture = t;
			textureVersion = v;
		}
		return t;
	}

	private static void fetch(String uuid) {
		try {
			String host = sessionHost();
			String body = get(host + "/session/minecraft/profile/" + uuid, MAX_PROFILE, "application/json");
			if (body == null) {
				return;
			}
			JsonObject profile = JsonParser.parseString(body).getAsJsonObject();
			JsonElement props = profile.get("properties");
			if (props == null || !props.isJsonArray()) {
				return;
			}
			for (JsonElement p : (JsonArray) props) {
				if (!p.isJsonObject() || !"textures".equals(str(p.getAsJsonObject(), "name"))) {
					continue;
				}
				String value = str(p.getAsJsonObject(), "value");
				if (value == null) {
					return;
				}
				JsonObject textures = JsonParser.parseString(new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8))
					.getAsJsonObject().getAsJsonObject("textures");
				JsonObject skin = textures == null ? null : textures.getAsJsonObject("SKIN");
				String url = skin == null ? null : str(skin, "url");
				if (url == null || !allowed(url, host)) {
					return;
				}
				JsonObject meta = skin.getAsJsonObject("metadata");
				boolean thin = meta != null && "slim".equals(str(meta, "model"));
				byte[] png = bytes(url.startsWith("http://textures.minecraft.net/") ? "https://" + url.substring(7) : url);
				if (png == null) {
					return;
				}
				CapePng.Image img = CapePng.decode(png, 64, 64);
				int[] px = img.width() == 64 && img.height() == 64 ? img.argb() : img.width() == 64 && img.height() == 32 ? widen(img.argb()) : null;
				// An account switch while this was read: the skin is the old account's, not shown.
				if (px != null && uuid.equals(account)) {
					slim = thin;
					pixels = px;
					version++;
				}
				return;
			}
		} catch (CapePng.Refused | RuntimeException e) {
			// No skin: the Store's pictures go on without it.
		} finally {
			if (uuid.equals(account)) {
				done = true;
			}
		}
	}

	/** The session server the game uses (authlib's own setting), without a trailing slash. */
	private static String sessionHost() {
		String host = System.getProperty("minecraft.api.session.host", "https://sessionserver.mojang.com");
		return host.endsWith("/") ? host.substring(0, host.length() - 1) : host;
	}

	/** Whether a skin may come from {@code url}: Mojang's texture host, or the session server's own host. Pure. */
	static boolean allowed(String url, String sessionHost) {
		try {
			URI u = URI.create(url);
			String h = u.getHost();
			if (h == null || u.getUserInfo() != null) {
				return false;
			}
			if (h.toLowerCase(Locale.ROOT).equals("textures.minecraft.net")) {
				return true;
			}
			URI s = URI.create(sessionHost);
			return h.equalsIgnoreCase(s.getHost()) && u.getPort() == s.getPort() && u.getScheme().equalsIgnoreCase(s.getScheme())
				&& !sessionHost.equals("https://sessionserver.mojang.com");
		} catch (IllegalArgumentException e) {
			return false;
		}
	}

	private static @Nullable String get(String url, int max, String accept) {
		byte[] b = fetchBytes(url, max, accept);
		return b == null ? null : new String(b, StandardCharsets.UTF_8);
	}

	private static byte @Nullable [] bytes(String url) {
		return fetchBytes(url, MAX_PNG, "image/png");
	}

	private static byte @Nullable [] fetchBytes(String url, int max, String accept) {
		try {
			HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).header("User-Agent", "Flint Client")
				.header("Accept", accept).GET().build();
			// The host can be set by the launch (the session host), so its answer is capped while it is read: a Content-Length
			// over the cap is refused before any of it, and no more than the cap and a byte is ever read.
			HttpResponse<java.io.InputStream> response = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
			try (java.io.InputStream in = response.body()) {
				if (response.statusCode() != 200 || response.headers().firstValueAsLong("Content-Length").orElse(0L) > max) {
					return null;
				}
				byte[] body = in.readNBytes(max + 1);
				return body.length <= max ? body : null;
			}
		} catch (java.io.IOException | IllegalArgumentException e) {
			return null;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return null;
		}
	}

	private static @Nullable String str(JsonObject o, String key) {
		JsonElement e = o.get(key);
		return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
	}

	/** A legacy 64 × 32 skin in the 64 × 64 layout: the right leg and arm copied, mirrored, as the left ones (as Minecraft does). Pure. */
	static int[] widen(int[] legacy) {
		int[] out = new int[64 * 64];
		System.arraycopy(legacy, 0, out, 0, 64 * 32);
		int[][] rects = {
			{4, 16, 16, 32, 4, 4}, {8, 16, 16, 32, 4, 4}, {0, 20, 24, 32, 4, 12}, {4, 20, 16, 32, 4, 12}, {8, 20, 8, 32, 4, 12},
			{12, 20, 16, 32, 4, 12}, {44, 16, -8, 32, 4, 4}, {48, 16, -8, 32, 4, 4}, {40, 20, 0, 32, 4, 12}, {44, 20, -8, 32, 4, 12},
			{48, 20, -16, 32, 4, 12}, {52, 20, -8, 32, 4, 12}};
		for (int[] r : rects) {
			for (int dy = 0; dy < r[5]; dy++) {
				for (int dx = 0; dx < r[4]; dx++) {
					int from = (r[1] + dy) * 64 + r[0] + dx;
					int to = (r[1] + dy + r[3]) * 64 + r[0] + r[2] + (r[4] - 1 - dx);
					out[to] = out[from];
				}
			}
		}
		return out;
	}
}

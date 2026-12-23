package com.flintclient.client.backdrop.live;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * The Minecraft client jar whose textures Flint Live wears on every line, pinned to {@link #PINNED} so the picture never changes
 * when a new version ships: a copy the launcher installed, Flint's own cached copy, or one fetched once per game start from
 * Mojang's official version manifest (its SHA1 checked before use). Nothing of Mojang's ships in Flint. Pure JDK, no game
 * classes: the fetch runs on a background thread and only ever writes into Flint's own cache folder.
 */
public final class LiveTextureJar {
	/** The version whose textures Flint Live wears; the newest release instead only when the manifest no longer lists it. */
	public static final String PINNED = "26.4.1";
	/** Mojang's official version manifest. */
	public static final String MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";

	/** Opens {@code url} from byte {@code from} (0: all of it); throws when it can't (offline, an error status). */
	public interface Http {
		InputStream open(String url, long from) throws IOException;
	}

	/** One client download, as the version file gives it. */
	public record Download(String id, String url, String sha1, long size) {
	}

	private LiveTextureJar() {
	}

	/** The pinned version's client download from the manifest and its version file; the newest release's when it is gone. */
	public static Download resolve(Http http) throws IOException {
		Map<?, ?> manifest = object(read(http, MANIFEST));
		Object list = manifest.get("versions");
		if (!(list instanceof List<?> versions)) {
			throw new IOException("the manifest lists no versions");
		}
		Map<?, ?> pick = find(versions, PINNED);
		if (pick == null && manifest.get("latest") instanceof Map<?, ?> latest && latest.get("release") instanceof String release) {
			pick = find(versions, release);
		}
		if (pick == null || !(pick.get("url") instanceof String versionUrl) || !(pick.get("id") instanceof String id)) {
			throw new IOException("no release in the manifest");
		}
		Map<?, ?> version = object(read(http, versionUrl));
		if (!(version.get("downloads") instanceof Map<?, ?> downloads) || !(downloads.get("client") instanceof Map<?, ?> client)
			|| !(client.get("url") instanceof String url) || !(client.get("sha1") instanceof String sha1)
			|| !(client.get("size") instanceof Number size)) {
			throw new IOException("no client download for " + id);
		}
		return new Download(id, url, sha1.toLowerCase(Locale.ROOT), size.longValue());
	}

	/**
	 * The jar for {@code id} already in {@code dir} when it is whole (the size its marker records, written only after the SHA1
	 * matched): no hashing on the caller's thread. Null when there is none.
	 */
	public static File cached(File dir, String id) {
		File jar = new File(dir, "client-" + id + ".jar");
		File mark = new File(dir, jar.getName() + ".ok");
		try {
			if (jar.isFile() && mark.isFile()) {
				String[] m = new String(Files.readAllBytes(mark.toPath()), StandardCharsets.UTF_8).trim().split(" ");
				if (m.length == 2 && Long.parseLong(m[1]) == jar.length()) {
					return jar;
				}
			}
		} catch (IOException | RuntimeException e) {
			return null;
		}
		return null;
	}

	/**
	 * One attempt (call it once per game start, on a background thread): the client jar of the pinned version (or the newest
	 * release when it is gone), as {@code installed} finds it, or Flint's cached copy, or fetched into {@code dir}, resuming a
	 * partial download and checked against the manifest's size and SHA1. Null when anything fails (offline, a mismatch): the
	 * caller keeps its fallback, with no retry until the next start.
	 */
	public static File fetch(File dir, Http http, Function<String, File> installed) {
		try {
			Download d = resolve(http);
			File inst = installed.apply(d.id());
			if (inst != null) {
				return inst;
			}
			File have = cached(dir, d.id());
			if (have != null) {
				return have;
			}
			Files.createDirectories(dir.toPath());
			File jar = new File(dir, "client-" + d.id() + ".jar");
			File part = new File(dir, jar.getName() + ".part");
			long from = part.isFile() ? part.length() : 0;
			if (from > d.size()) {
				Files.deleteIfExists(part.toPath());
				from = 0;
			}
			if (from < d.size()) {
				try (InputStream in = http.open(d.url(), from); OutputStream out = new FileOutputStream(part, from > 0)) {
					byte[] buf = new byte[1 << 16];
					long left = d.size() - from;
					int n;
					while (left > 0 && (n = in.read(buf, 0, (int) Math.min(buf.length, left))) > 0) {
						out.write(buf, 0, n);
						left -= n;
					}
				}
			}
			if (part.length() != d.size() || !d.sha1().equals(sha1(part))) {
				// A partial file (offline mid-way) stays for the next start to resume; a whole one that doesn't match goes.
				if (part.length() >= d.size()) {
					Files.deleteIfExists(part.toPath());
				}
				return null;
			}
			Files.move(part.toPath(), jar.toPath(), StandardCopyOption.REPLACE_EXISTING);
			Files.write(new File(dir, jar.getName() + ".ok").toPath(), (d.sha1() + " " + d.size()).getBytes(StandardCharsets.UTF_8));
			return jar;
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	/** Mojang's servers over HTTPS: short timeouts, a range request to resume (a server that ignores it is skipped ahead). */
	public static Http web() {
		return (url, from) -> {
			HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
			c.setConnectTimeout(10_000);
			c.setReadTimeout(30_000);
			c.setRequestProperty("User-Agent", "Flint Client");
			if (from > 0) {
				c.setRequestProperty("Range", "bytes=" + from + "-");
			}
			int status = c.getResponseCode();
			if (status != 200 && status != 206) {
				c.disconnect();
				throw new IOException("HTTP " + status + " for " + url);
			}
			InputStream in = c.getInputStream();
			if (from > 0 && status == 200) {
				long skip = from;
				while (skip > 0) {
					long k = in.skip(skip);
					if (k <= 0) {
						in.close();
						throw new IOException("short body");
					}
					skip -= k;
				}
			}
			return in;
		};
	}

	static String sha1(File f) throws IOException {
		try {
			MessageDigest md = MessageDigest.getInstance("SHA-1");
			try (InputStream in = Files.newInputStream(f.toPath())) {
				byte[] buf = new byte[1 << 16];
				int n;
				while ((n = in.read(buf)) > 0) {
					md.update(buf, 0, n);
				}
			}
			StringBuilder sb = new StringBuilder();
			for (byte b : md.digest()) {
				sb.append(String.format(Locale.ROOT, "%02x", b));
			}
			return sb.toString();
		} catch (NoSuchAlgorithmException e) {
			throw new IOException(e);
		}
	}

	private static String read(Http http, String url) throws IOException {
		try (InputStream in = http.open(url, 0)) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	private static Map<?, ?> object(String json) throws IOException {
		try {
			if (new LiveModels.Json(json).value() instanceof Map<?, ?> m) {
				return m;
			}
		} catch (RuntimeException e) {
			throw new IOException("bad JSON", e);
		}
		throw new IOException("not a JSON object");
	}

	private static Map<?, ?> find(List<?> versions, String id) {
		for (Object v : versions) {
			if (v instanceof Map<?, ?> m && id.equals(m.get("id"))) {
				return m;
			}
		}
		return null;
	}
}

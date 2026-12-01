package com.flintclient.client.control.feature.clips;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * Flint Clips' library on disk: {@code <root>/<id>/clip.mp4 + meta.json + thumb.jpg (+ clip.flintpov)}; {@code <root>/.buffer}
 * (the rolling buffer) and {@code <root>/exports} (the default export folder) are not clips. Plain file work; callers run it
 * off the render thread.
 */
public final class ClipLibrary {
	public static final String VIDEO = "clip.mp4";
	public static final String META = "meta.json";
	public static final String THUMB = "thumb.jpg";
	public static final String POV = "clip.flintpov";
	public static final String BUFFER_DIR = ".buffer";
	public static final String EXPORTS_DIR = "exports";
	static final int FORMAT = 1;

	private static final DateTimeFormatter ID = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS", Locale.ROOT).withZone(ZoneId.systemDefault());

	private final Path root;

	public ClipLibrary(Path root) {
		this.root = root;
	}

	public Path root() {
		return root;
	}

	public Path bufferDir() {
		return root.resolve(BUFFER_DIR);
	}

	public Path defaultExportDir() {
		return root.resolve(EXPORTS_DIR);
	}

	/** A new, unused clip folder for a clip whose last frame is at {@code epochMs} (created). */
	public Path newClipFolder(long epochMs) throws IOException {
		Files.createDirectories(root);
		String base = ID.format(Instant.ofEpochMilli(epochMs));
		Path dir = root.resolve(base);
		for (int i = 2; Files.exists(dir); i++) {
			dir = root.resolve(base + "-" + i);
		}
		Files.createDirectories(dir);
		return dir;
	}

	/** What {@code meta.json} holds (everything else in {@link ClipInfo} is derived from the folder). */
	public record Meta(String title, long created, long start, long durationMs, int width, int height, int fps, boolean audio,
			String minecraft, String server, String encoder) {
	}

	public static void writeMeta(Path folder, Meta m) throws IOException {
		JsonObject o = new JsonObject();
		o.addProperty("format", FORMAT);
		o.addProperty("id", folder.getFileName().toString());
		o.addProperty("title", m.title);
		o.addProperty("created", m.created);
		o.addProperty("start", m.start);
		o.addProperty("durationMs", m.durationMs);
		o.addProperty("width", m.width);
		o.addProperty("height", m.height);
		o.addProperty("fps", m.fps);
		o.addProperty("audio", m.audio);
		o.addProperty("minecraft", m.minecraft);
		o.addProperty("server", m.server);
		o.addProperty("encoder", m.encoder);
		Path video = folder.resolve(VIDEO);
		o.addProperty("bytes", Files.isRegularFile(video) ? Files.size(video) : 0);
		Path tmp = folder.resolve(META + ".tmp");
		Files.writeString(tmp, o.toString(), StandardCharsets.UTF_8);
		Files.move(tmp, folder.resolve(META), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	/** The clip in {@code folder}, or null when it isn't a finished clip (no video or no readable metadata). */
	public static @Nullable ClipInfo read(Path folder) {
		Path video = folder.resolve(VIDEO);
		Path meta = folder.resolve(META);
		if (!Files.isRegularFile(video) || !Files.isRegularFile(meta)) {
			return null;
		}
		try {
			JsonObject o = JsonParser.parseString(Files.readString(meta, StandardCharsets.UTF_8)).getAsJsonObject();
			Path thumb = folder.resolve(THUMB);
			Path pov = folder.resolve(POV);
			return new ClipInfo(folder.getFileName().toString(), str(o, "title"), num(o, "created"), num(o, "start"), num(o, "durationMs"),
					Files.size(video), (int) num(o, "width"), (int) num(o, "height"), (int) num(o, "fps"),
					o.has("audio") && o.get("audio").getAsBoolean(), str(o, "minecraft"), str(o, "server"), video,
					Files.isRegularFile(thumb) ? thumb : null, Files.isRegularFile(pov) ? pov : null);
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	private static String str(JsonObject o, String k) {
		return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
	}

	private static long num(JsonObject o, String k) {
		return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsLong() : 0;
	}

	/** Every clip, newest first. */
	public List<ClipInfo> list() {
		List<ClipInfo> out = new ArrayList<>();
		if (!Files.isDirectory(root)) {
			return out;
		}
		try (DirectoryStream<Path> dirs = Files.newDirectoryStream(root, Files::isDirectory)) {
			for (Path d : dirs) {
				String name = d.getFileName().toString();
				if (name.startsWith(".") || name.equals(EXPORTS_DIR)) {
					continue;
				}
				ClipInfo c = read(d);
				if (c != null) {
					out.add(c);
				}
			}
		} catch (IOException ignored) {
			// an unreadable library lists as empty
		}
		out.sort(Comparator.comparingLong(ClipInfo::createdEpochMs).thenComparing(ClipInfo::id).reversed());
		return out;
	}

	public @Nullable ClipInfo find(String id) {
		if (!validId(id)) {
			return null;
		}
		return read(root.resolve(id));
	}

	/** Ids are folder names this library made: no separators, no dot names (so an id can never leave the library). */
	static boolean validId(@Nullable String id) {
		return id != null && !id.isEmpty() && !id.startsWith(".") && id.matches("[0-9A-Za-z_-]+") && !id.equals(EXPORTS_DIR);
	}

	public @Nullable ClipInfo rename(String id, String title) throws IOException {
		ClipInfo c = find(id);
		if (c == null) {
			return null;
		}
		String t = title == null ? "" : title.strip();
		if (t.length() > 80) {
			t = t.substring(0, 80);
		}
		writeMeta(c.folder(), new Meta(t, c.createdEpochMs(), c.startEpochMs(), c.durationMs(), c.width(), c.height(), c.fps(), c.hasAudio(),
				c.minecraftVersion(), c.server(), encoderOf(c.folder())));
		return read(c.folder());
	}

	private static String encoderOf(Path folder) {
		try {
			return str(JsonParser.parseString(Files.readString(folder.resolve(META), StandardCharsets.UTF_8)).getAsJsonObject(), "encoder");
		} catch (IOException | RuntimeException e) {
			return "";
		}
	}

	/** Deletes the clip's whole folder (video, metadata, thumbnail, POV sidecar). True when it existed. */
	public boolean delete(String id) throws IOException {
		if (!validId(id)) {
			return false;
		}
		Path dir = root.resolve(id);
		if (!Files.isDirectory(dir)) {
			return false;
		}
		deleteTree(dir);
		return true;
	}

	public static void deleteTree(Path dir) throws IOException {
		if (!Files.exists(dir)) {
			return;
		}
		try (Stream<Path> walk = Files.walk(dir)) {
			for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
				Files.deleteIfExists(p);
			}
		}
	}

	/**
	 * Copies the clip's video to {@code folder} as {@code <name>.mp4} (title, else id; characters Windows can't name a file
	 * with become "_"; " (2)", " (3)" on a clash). A copy, not a re-encode: the clip is already a finished MP4.
	 */
	public static Path export(ClipInfo clip, Path folder) throws IOException {
		Files.createDirectories(folder);
		String base = fileName(clip.title().isBlank() ? "Flint clip " + clip.id() : clip.title());
		Path out = folder.resolve(base + ".mp4");
		for (int i = 2; Files.exists(out); i++) {
			out = folder.resolve(base + " (" + i + ").mp4");
		}
		Path tmp = folder.resolve(out.getFileName() + ".part");
		Files.copy(clip.video(), tmp, StandardCopyOption.REPLACE_EXISTING);
		Files.move(tmp, out, StandardCopyOption.ATOMIC_MOVE);
		return out;
	}

	static String fileName(String s) {
		String t = s.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").strip();
		while (t.endsWith(".")) {
			t = t.substring(0, t.length() - 1);
		}
		if (t.isEmpty()) {
			t = "clip";
		}
		String upper = t.toUpperCase(Locale.ROOT);
		if (upper.matches("CON|PRN|AUX|NUL|COM[0-9]|LPT[0-9]")) {
			t = "_" + t;
		}
		return t.length() > 100 ? t.substring(0, 100) : t;
	}

	/** Resolves the player's export path: blank or unusable → the default. */
	public Path exportDir(@Nullable String setting) {
		if (setting == null || setting.isBlank()) {
			return defaultExportDir();
		}
		try {
			String s = setting.strip();
			if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
				s = s.substring(1, s.length() - 1);
			}
			Path p = Path.of(s);
			return p.isAbsolute() ? p : defaultExportDir();
		} catch (RuntimeException e) {
			return defaultExportDir();
		}
	}
}

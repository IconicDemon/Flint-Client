package com.flintclient.client.control.store;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One JSON settings file, read once and written only on purpose. The rules, so a player never loses settings:
 * <ul>
 * <li>Writes go to {@code <file>.tmp} and are then moved over the file atomically (a plain replace only where the
 * file system can't move atomically), so a crash mid-write never leaves half a file.</li>
 * <li>The parsed object is kept and saved back with only the known fields updated, so keys this version
 * doesn't know (from a newer Flint, or added by hand) survive.</li>
 * <li>A file that isn't a JSON object (or isn't UTF-8 text) is copied (never moved) to
 * {@code <name>.damaged-<yyyyMMdd-HHmmss>.json}, and defaults are used with a {@link #notice()}. The original is
 * replaced only by a later deliberate save.</li>
 * <li>A file from a newer schema, or with a schema this version can't make sense of, is read for what this
 * version understands and never written.</li>
 * <li>A missing file means defaults, no notice, and nothing written until something changes.</li>
 * </ul>
 * Single values that are wrong are the owner's business (it reads each field with a default). Render thread
 * only; files are small and written only on player actions.
 */
public final class JsonStore {
	private static final Logger LOGGER = LoggerFactory.getLogger("Flint Client");
	/** Nulls are written, not dropped: an unknown key holding null is still someone's data. */
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().serializeNulls().create();
	private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
	static final String SCHEMA_KEY = "schema";
	/** {@link #fileSchema()} for a schema that is there but isn't a whole number from 1 up. */
	public static final int UNKNOWN_SCHEMA = -1;

	/** What was found on disk. */
	public enum State {
		/** No file yet. */
		MISSING,
		/** Read normally. */
		LOADED,
		/** Not usable JSON; a copy was kept and defaults are in use. */
		DAMAGED,
		/** Written by a newer Flint (or with a schema that can't be understood); read-only. */
		NEWER,
		/** Couldn't be read or copied at all (an I/O error); read-only so it is never replaced blindly. */
		UNREADABLE
	}

	private final Path file;
	private final int schema;
	private final Clock clock;

	private boolean loaded;
	private JsonObject root = new JsonObject();
	private State state = State.MISSING;
	private int fileSchema;
	private @Nullable String notice;
	private @Nullable Path damagedCopy;
	private boolean dirty;
	/** Whether a damaged file gives up the settings it still holds whole ({@link #salvaging}). */
	private boolean salvage;
	private boolean recovered;

	/** A store for {@code file}, which this version writes as {@code schema}. */
	public JsonStore(Path file, int schema) {
		this(file, schema, Clock.systemDefaultZone());
	}

	JsonStore(Path file, int schema, Clock clock) {
		this.file = file;
		this.schema = schema;
		this.clock = clock;
	}

	public Path file() {
		return file;
	}

	/**
	 * A damaged file (cut short, a stray character, not UTF-8) gives up every value it still holds whole instead of all
	 * defaults: the copy is kept as always, and the original is still only replaced by a later deliberate save. Call before
	 * the first read.
	 */
	public JsonStore salvaging() {
		salvage = true;
		return this;
	}

	/** The file's contents (read on first use). Update fields in place, then {@link #markDirty()}. */
	public JsonObject root() {
		load();
		return root;
	}

	public State state() {
		load();
		return state;
	}

	/**
	 * The schema the file says it has: 0 when there is no file, 1 when the file doesn't say, and
	 * {@link #UNKNOWN_SCHEMA} when it says something that isn't a whole number from 1 up.
	 */
	public int fileSchema() {
		load();
		return fileSchema;
	}

	/** A sentence for the Control Center when the file couldn't be used as is, otherwise null. */
	public @Nullable String notice() {
		load();
		return notice;
	}

	/** Whether a damaged file's whole settings were kept ({@link #salvaging}) instead of defaults. */
	public boolean recovered() {
		load();
		return recovered;
	}

	/** The copy made of a damaged file, or null. */
	public @Nullable Path damagedCopy() {
		load();
		return damagedCopy;
	}

	/**
	 * Makes sure a file that couldn't be used has a copy next to it before its owner deletes it: the copy made
	 * when it was read, or one made now (a file that couldn't be read at first may be readable now). Returns
	 * the copy, or null when no copy could be made, in which case the file must not be deleted.
	 */
	public @Nullable Path keepCopy() {
		load();
		if (damagedCopy == null && Files.exists(file)) {
			try {
				damagedCopy = copyOfDamaged();
			} catch (IOException | RuntimeException e) {
				LOGGER.warn("Couldn't keep a copy of {}", file, e);
			}
		}
		return damagedCopy;
	}

	/** True when this file must not be written (newer schema, or unreadable and not copied). */
	public boolean readOnly() {
		load();
		return state == State.NEWER || state == State.UNREADABLE;
	}

	public void markDirty() {
		dirty = true;
	}

	public boolean dirty() {
		return dirty;
	}

	/**
	 * Writes the file if something changed and writing is allowed. Returns true when the file on disk now
	 * matches memory (including when there was nothing to write). With {@link #writeInBackground} on (the game), the
	 * text is taken here and written by the writer thread a moment later; true then means it is on its way.
	 */
	public boolean save() {
		load();
		if (!dirty) {
			return true;
		}
		if (readOnly()) {
			return false;
		}
		root.addProperty(SCHEMA_KEY, schema);
		try {
			String text = GSON.toJson(root) + "\n";
			if (background) {
				Writer.submit(file, text);
			} else {
				writeAtomically(file, text);
			}
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("Couldn't save {}", file, e);
			return false;
		}
		dirty = false;
		state = State.LOADED;
		fileSchema = schema;
		// The damaged original has now been replaced on purpose; the kept copy stays, but there is nothing left to warn about.
		notice = null;
		return true;
	}

	/**
	 * Deletes the file, together with any write of it still waiting (which would otherwise bring it back). Memory is left
	 * as it is.
	 */
	public void deleteFile() throws IOException {
		synchronized (Writer.IO) {
			Writer.cancel(file);
			Files.deleteIfExists(file);
		}
	}

	/**
	 * From now on {@link #save} hands the file's text to one background writer instead of writing on the calling thread
	 * (the render thread, where a write that has to wait out an antivirus scan stalled a frame for up to ~0.7 s). The writer
	 * waits half a second so a burst of changes is one write (the newest text of each file wins), keeps the
	 * temporary file and atomic move, and everything still waiting is written at once by {@link #flushAll} (on quit, by a
	 * shutdown hook, before another game takes over) and before any store reads a file that is still waiting.
	 */
	public static void writeInBackground() {
		Writer.start();
	}

	/** Writes every file still waiting for the background writer, now, on this thread. A no-op when nothing is. */
	public static void flushAll() {
		Writer.flush(null);
	}

	private static volatile boolean background;

	/** The one background writer ({@link #writeInBackground}). */
	private static final class Writer {
		static final long DELAY_MS = 500;
		/** Held while any file is written, so the writer and a flush never write the same file at once (or out of order). */
		static final Object IO = new Object();
		/** Guards {@link #PENDING} and {@link #due}; taken inside {@link #IO}, never the other way round. */
		private static final Object QUEUE = new Object();
		private static final java.util.Map<Path, String> PENDING = new java.util.LinkedHashMap<>();
		private static long due;

		static void start() {
			synchronized (QUEUE) {
				if (background) {
					return;
				}
				Thread thread = new Thread(Writer::run, "Flint settings writer");
				thread.setDaemon(true);
				thread.setPriority(com.flintclient.client.perf.ThreadPriority.BACKGROUND);
				thread.start();
				try {
					Runtime.getRuntime().addShutdownHook(new Thread(JsonStore::flushAll, "Flint settings flush"));
				} catch (IllegalStateException | SecurityException e) {
					// Already shutting down: saves stay on the calling thread.
					return;
				}
				background = true;
			}
		}

		static void submit(Path file, String text) {
			synchronized (QUEUE) {
				if (PENDING.isEmpty()) {
					due = System.nanoTime() + DELAY_MS * 1_000_000L;
				}
				PENDING.put(file, text);
				QUEUE.notifyAll();
			}
		}

		static void cancel(Path file) {
			synchronized (QUEUE) {
				PENDING.remove(file);
			}
		}

		static boolean waiting(Path file) {
			synchronized (QUEUE) {
				return PENDING.containsKey(file);
			}
		}

		/** Writes what is waiting ({@code only} that file when not null) on this thread. */
		static void flush(@Nullable Path only) {
			synchronized (IO) {
				java.util.Map<Path, String> batch;
				synchronized (QUEUE) {
					if (PENDING.isEmpty()) {
						return;
					}
					if (only != null) {
						String text = PENDING.remove(only);
						if (text == null) {
							return;
						}
						batch = java.util.Collections.singletonMap(only, text);
					} else {
						batch = new java.util.LinkedHashMap<>(PENDING);
						PENDING.clear();
					}
				}
				for (java.util.Map.Entry<Path, String> entry : batch.entrySet()) {
					try {
						writeAtomically(entry.getKey(), entry.getValue());
					} catch (IOException | RuntimeException e) {
						LOGGER.warn("Couldn't save {}", entry.getKey(), e);
					}
				}
			}
		}

		private static void run() {
			while (true) {
				try {
					synchronized (QUEUE) {
						while (PENDING.isEmpty()) {
							QUEUE.wait();
						}
						long wait;
						while (!PENDING.isEmpty() && (wait = due - System.nanoTime()) > 0) {
							QUEUE.wait(Math.max(1L, wait / 1_000_000L));
						}
					}
					flush(null);
				} catch (InterruptedException e) {
					// A daemon: keep going until the game ends (the shutdown hook writes what is left).
				} catch (RuntimeException | Error e) {
					LOGGER.warn("Flint's settings writer hit a problem", e);
				}
			}
		}
	}

	/** Reads the file once. */
	private void load() {
		if (loaded) {
			return;
		}
		loaded = true;
		if (background && Writer.waiting(file)) {
			// Another store (or this one before) still has this file on its way: read what was saved, not what was there.
			Writer.flush(file);
		}
		root = fresh();
		if (!Files.exists(file)) {
			state = State.MISSING;
			return;
		}
		String text;
		try {
			text = Files.readString(file, StandardCharsets.UTF_8);
		} catch (CharacterCodingException e) {
			// Not UTF-8 (saved by an editor in another encoding, say): unusable as is, but its bytes can still be copied aside,
			// and read as Latin-1 (every byte a character; the keys are ASCII) for what can be salvaged.
			damaged(latin1());
			return;
		} catch (IOException | RuntimeException e) {
			// Not even readable: copying would fail too, so leave the file exactly as it is.
			LOGGER.warn("Couldn't read {}; using defaults and leaving the file alone", file, e);
			state = State.UNREADABLE;
			notice = name() + " couldn't be read, so Flint is using defaults and won't change it.";
			return;
		}
		if (text.startsWith("\uFEFF")) {
			// A byte order mark, as some Windows editors write: not part of the JSON.
			text = text.substring(1);
		}
		JsonElement parsed;
		try {
			parsed = JsonParser.parseString(text);
		} catch (JsonParseException | IllegalStateException e) {
			parsed = null;
		}
		if (parsed == null || !parsed.isJsonObject()) {
			damaged(text);
			return;
		}
		JsonObject object = parsed.getAsJsonObject();
		fileSchema = schemaOf(object);
		root = object;
		if (fileSchema == UNKNOWN_SCHEMA) {
			state = State.NEWER;
			notice = name() + " has a version number Flint doesn't recognise; changes won't be saved.";
			LOGGER.warn("{} has an unrecognised schema {}; reading it without saving", file, object.get(SCHEMA_KEY));
			return;
		}
		if (fileSchema > schema) {
			state = State.NEWER;
			notice = "Saved by a newer Flint version; changes won't be saved.";
			LOGGER.warn("{} is from a newer Flint (schema {}, this version writes {}); reading it without saving", file, fileSchema, schema);
			return;
		}
		state = State.LOADED;
	}

	private void damaged(@Nullable String text) {
		try {
			damagedCopy = copyOfDamaged();
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("{} couldn't be read, and copying it failed; using defaults and leaving the file alone", file, e);
			state = State.UNREADABLE;
			notice = name() + " couldn't be read, so Flint is using defaults and won't change it.";
			return;
		}
		state = State.DAMAGED;
		JsonObject kept = salvage && text != null ? salvaged(text) : null;
		int keptSchema = kept == null ? UNKNOWN_SCHEMA : schemaOf(kept);
		if (kept != null && kept.size() > (kept.has(SCHEMA_KEY) ? 1 : 0) && keptSchema != UNKNOWN_SCHEMA && keptSchema <= schema) {
			// What was whole is used (nothing is written until something changes, and then over the copy-protected original).
			root = kept;
			fileSchema = keptSchema;
			recovered = true;
			notice = name() + " was damaged. Flint saved a copy as " + damagedCopy.getFileName() + " and kept the settings it could read.";
			LOGGER.warn("{} was damaged; kept a copy as {} and recovered the settings it could read", file, damagedCopy.getFileName());
			return;
		}
		notice = name() + " couldn't be read. Flint saved a copy as " + damagedCopy.getFileName() + " and is using defaults.";
		LOGGER.warn("{} couldn't be read; kept a copy as {} and using defaults", file, damagedCopy.getFileName());
	}

	private @Nullable String latin1() {
		try {
			return new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	/**
	 * Every member of {@code text}'s top-level object that is whole, read strictly up to the first fault: a member counts only
	 * once what follows it (a comma or the closing brace) has been read too, so a value cut short ({@code 0.6} cut to {@code 0})
	 * is never taken. Objects inside are salvaged the same way. Null when the text doesn't start as an object.
	 */
	static @Nullable JsonObject salvaged(String text) {
		JsonObject out = new JsonObject();
		try (com.google.gson.stream.JsonReader in = new com.google.gson.stream.JsonReader(new java.io.StringReader(text.startsWith("\uFEFF") ? text.substring(1) : text))) {
			if (in.peek() != com.google.gson.stream.JsonToken.BEGIN_OBJECT) {
				return null;
			}
			salvageObject(in, out);
		} catch (IOException | RuntimeException e) {
			// The fault: what was whole before it is kept.
		}
		return out;
	}

	private static void salvageObject(com.google.gson.stream.JsonReader in, JsonObject into) throws IOException {
		in.beginObject();
		while (in.hasNext()) {
			String name = in.nextName();
			if (in.peek() == com.google.gson.stream.JsonToken.BEGIN_OBJECT) {
				JsonObject child = new JsonObject();
				try {
					salvageObject(in, child);
				} finally {
					if (child.size() > 0) {
						into.add(name, child);
					}
				}
				continue;
			}
			JsonElement value = value(in);
			// Whole only once the next comma or the closing brace is there.
			in.peek();
			into.add(name, value);
		}
		in.endObject();
	}

	private static JsonElement value(com.google.gson.stream.JsonReader in) throws IOException {
		switch (in.peek()) {
			case STRING:
				return new JsonPrimitive(in.nextString());
			case NUMBER:
				return new JsonPrimitive(new java.math.BigDecimal(in.nextString()));
			case BOOLEAN:
				return new JsonPrimitive(in.nextBoolean());
			case NULL:
				in.nextNull();
				return com.google.gson.JsonNull.INSTANCE;
			case BEGIN_ARRAY: {
				com.google.gson.JsonArray array = new com.google.gson.JsonArray();
				in.beginArray();
				while (in.hasNext()) {
					array.add(in.peek() == com.google.gson.stream.JsonToken.BEGIN_OBJECT ? wholeObject(in) : value(in));
				}
				in.endArray();
				return array;
			}
			default:
				throw new IOException("unexpected " + in.peek());
		}
	}

	/** An object inside an array: whole or not at all (the array it is in is then not taken either). */
	private static JsonObject wholeObject(com.google.gson.stream.JsonReader in) throws IOException {
		JsonObject object = new JsonObject();
		in.beginObject();
		while (in.hasNext()) {
			String name = in.nextName();
			object.add(name, in.peek() == com.google.gson.stream.JsonToken.BEGIN_OBJECT ? wholeObject(in) : value(in));
		}
		in.endObject();
		return object;
	}

	/** Copies the damaged file next to itself, reusing an identical earlier copy so restarts don't pile them up. */
	private Path copyOfDamaged() throws IOException {
		String stem = stem();
		Path dir = file.toAbsolutePath().getParent();
		try (DirectoryStream<Path> siblings = Files.newDirectoryStream(dir, stem + ".damaged-*.json")) {
			for (Path sibling : siblings) {
				if (Files.isRegularFile(sibling) && Files.mismatch(file, sibling) == -1L) {
					return sibling;
				}
			}
		}
		String base = stem + ".damaged-" + LocalDateTime.now(clock).format(STAMP);
		Path copy = dir.resolve(base + ".json");
		for (int n = 2; Files.exists(copy); n++) {
			copy = dir.resolve(base + "-" + n + ".json");
		}
		Files.copy(file, copy);
		return copy;
	}

	private JsonObject fresh() {
		JsonObject object = new JsonObject();
		object.addProperty(SCHEMA_KEY, schema);
		return object;
	}

	private String name() {
		return file.getFileName().toString();
	}

	private String stem() {
		String name = name();
		return name.endsWith(".json") ? name.substring(0, name.length() - ".json".length()) : name;
	}

	/**
	 * The file's schema number. A missing one (or null) counts as 1, the first layout; a number written as text
	 * is read as that number; anything past {@code int} counts as the newest possible. Anything else (another
	 * type, a fraction, 0 or less) is {@link #UNKNOWN_SCHEMA}: the file can't be trusted to be ours to rewrite.
	 */
	static int schemaOf(JsonObject object) {
		JsonElement value = object.get(SCHEMA_KEY);
		if (value == null || value.isJsonNull()) {
			return 1;
		}
		if (!value.isJsonPrimitive()) {
			return UNKNOWN_SCHEMA;
		}
		JsonPrimitive primitive = value.getAsJsonPrimitive();
		double number;
		if (primitive.isNumber()) {
			number = primitive.getAsDouble();
		} else if (primitive.isString()) {
			try {
				number = Double.parseDouble(primitive.getAsString().strip());
			} catch (NumberFormatException e) {
				return UNKNOWN_SCHEMA;
			}
		} else {
			return UNKNOWN_SCHEMA;
		}
		if (!(number >= 1) || number != Math.rint(number)) {
			return UNKNOWN_SCHEMA;
		}
		return number >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) number;
	}

	/**
	 * Writes {@code content} to {@code target} through {@code <target>.tmp} and an atomic move, creating parent
	 * folders. Where the file system can't move atomically, a plain replace is used instead. The temporary file
	 * never outlives a failed write.
	 */
	static void writeAtomically(Path target, String content) throws IOException {
		Path parent = target.toAbsolutePath().getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		Path temp = target.resolveSibling(target.getFileName() + ".tmp");
		try {
			Files.writeString(temp, content, StandardCharsets.UTF_8);
			// Windows: an antivirus or indexer briefly holding the target (or a reader mid-open) makes the rename fail with
			// AccessDenied; it clears within milliseconds, so a few short retries keep the write from failing for nothing.
			for (int attempt = 0; ; attempt++) {
				try {
					moveIntoPlace(temp, target);
					break;
				} catch (java.nio.file.FileSystemException e) {
					if (attempt >= 9 || !(e instanceof java.nio.file.AccessDeniedException)) {
						throw e;
					}
					try {
						Thread.sleep(15L * (attempt + 1));
					} catch (InterruptedException ie) {
						Thread.currentThread().interrupt();
						throw e;
					}
				}
			}
		} finally {
			Files.deleteIfExists(temp);
		}
	}

	private static void moveIntoPlace(Path temp, Path target) throws IOException {
		try {
			Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
		} catch (AtomicMoveNotSupportedException e) {
			Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
		}
	}
}

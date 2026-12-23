package com.flintclient.client.module.social.chat;

import com.flintclient.client.module.account.LauncherLink.LinkException;
import com.flintclient.client.module.social.FriendsClient;
import com.flintclient.client.module.social.GroupsLink;
import com.flintclient.client.module.social.SocialLink;
import com.flintclient.client.module.social.SocialLink.Attachment;
import com.flintclient.client.module.social.SocialLink.Friends;
import com.flintclient.client.module.social.SocialLink.LocalFile;
import com.flintclient.client.module.social.SocialLink.Upload;
import com.flintclient.client.platform.Images;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Pixels;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import org.jspecify.annotations.Nullable;

/**
 * Chat files in the game: sending a file (a screenshot) to a friend, its progress and Cancel, pictures shown from messages,
 * and saving a file into Downloads. Everything goes through the Flint app over the game link ({@link SocialLink}: the app's
 * {@code attach}, {@code cancelUpload}, {@code attachment} and {@code saveAttachment}); the game never calls the server.
 *
 * <p><b>When files can't be sent</b> ({@link #canAttach}): no game link, a Flint app from before 1.0.9 (it doesn't know the
 * actions: asked once, with a Cancel of nothing), or the server without the attachment routes (the app says
 * {@code unavailable}: not deployed, 404). Then the paperclip hides and nothing else changes; files already in messages still
 * show. Nothing is retried on its own.
 *
 * <p>The calls run on two daemon threads of their own (actions, and file downloads, which may take a while) so neither holds the
 * Friends poll or the other up; their ends are plain fields the render thread reads. Platform-free.
 */
public final class ChatFiles {
	/** 5 MB, the server's limit. */
	public static final long MAX_FILE = SocialLink.MAX_FILE;
	/** Refused at once, unread (as the app: programs, scripts and every jar). */
	public static final Set<String> BLOCKED_EXTENSIONS = Set.of("exe", "msi", "bat", "cmd", "ps1", "sh", "vbs", "scr", "dll", "app", "dmg", "apk", "jar");
	/** What can be sent (the app's picker list); the app then checks the content itself, as the server does. */
	public static final Set<String> ALLOWED_EXTENSIONS = Set.of("png", "jpg", "jpeg", "gif", "webp", "mp4", "txt", "log", "litematic", "schem", "schematic",
		"nbt", "mcstructure", "zip");
	/** A file the game starts sending shows as "uploading" this long before the app lists it (or says why not). */
	static final long LOCAL_SHOWN_MILLIS = 15_000;
	/** A refusal shows this long (the app keeps a finished upload 10 s). */
	static final long FAILED_SHOWN_MILLIS = 10_000;
	/** Pictures kept as textures (the least recently drawn goes first). */
	static final int MAX_PICTURES = 32;
	/** A thumbnail or a large view is decoded from at most this (a message's file is at most 5 MB; a screenshot may be bigger). */
	static final long MAX_PICTURE_BYTES = 24L * 1024 * 1024;

	/** The app's calls, so tests can answer them. */
	public interface Link {
		SocialLink.Started attach(String playing, String to, String path, String body, boolean sensitive, String clientId) throws LinkException;

		void cancelUpload(String playing, String clientId) throws LinkException;

		LocalFile attachmentFile(String playing, String id) throws LinkException;

		String saveAttachment(String playing, String id) throws LinkException;

		/** A file for group {@code group} (the app's {@code groupAttach}; an app without groups can't). */
		default SocialLink.Started attachGroup(String playing, String group, String path, String body, boolean sensitive, String clientId)
			throws LinkException {
			throw new LinkException("unavailable", false);
		}
	}

	/** Whether this app and server can take files. */
	public enum Ability {
		/** Not asked yet (the paperclip waits: hidden). */
		UNKNOWN,
		ASKING,
		YES,
		/** No game link, an app before 1.0.9, or the server without the routes. */
		NO
	}

	private static volatile @Nullable ChatFiles shared;

	private final @Nullable Link link;
	private final Executor actions;
	private final Executor downloads;
	private final LongSupplier clock;
	private volatile Ability ability;
	private volatile @Nullable String lastError;
	/** After Flint didn't answer the question, it is asked again no sooner than this (never in a loop). */
	private volatile long probeAfter;
	static final long PROBE_RETRY_MILLIS = 30_000;
	/** Uploads the game started that the app hasn't listed yet (or refused at once). */
	private final Map<String, Local> local = new ConcurrentHashMap<>();
	private final Map<String, String> saved = new ConcurrentHashMap<>();
	private final Map<String, String> saving = new ConcurrentHashMap<>();
	private final Map<String, Picture> pictures = new LinkedHashMap<>(16, 0.75F, true);
	private @Nullable Friends friends;

	/** The background thread for disk and picture work (a picture's load, the screenshots folder's listing). */
	public Executor downloads() {
		return downloads;
	}

	public ChatFiles(@Nullable Link link, Executor actions, Executor downloads, LongSupplier clock) {
		this.link = link;
		this.actions = actions;
		this.downloads = downloads;
		this.clock = clock;
		this.ability = link == null ? Ability.NO : Ability.UNKNOWN;
	}

	/** The game's own: the game link to the app that started it (none: files can't be sent, pictures don't load). */
	public static ChatFiles get() {
		ChatFiles files = shared;
		if (files == null) {
			synchronized (ChatFiles.class) {
				files = shared;
				if (files == null) {
					SocialLink social = SocialLink.get();
					files = new ChatFiles(social == null ? null : of(social), thread("Flint chat files"), thread("Flint chat downloads"), System::currentTimeMillis);
					shared = files;
				}
			}
		}
		return files;
	}

	static Link of(SocialLink social) {
		return new Link() {
			@Override
			public SocialLink.Started attach(String playing, String to, String path, String body, boolean sensitive, String clientId) throws LinkException {
				return social.attach(playing, to, path, body, sensitive, clientId);
			}

			@Override
			public void cancelUpload(String playing, String clientId) throws LinkException {
				social.cancelUpload(playing, clientId);
			}

			@Override
			public LocalFile attachmentFile(String playing, String id) throws LinkException {
				return social.attachmentFile(playing, id);
			}

			@Override
			public String saveAttachment(String playing, String id) throws LinkException {
				return social.saveAttachment(playing, id);
			}

			@Override
			public SocialLink.Started attachGroup(String playing, String group, String path, String body, boolean sensitive, String clientId)
				throws LinkException {
				return GroupsLink.attach(social, playing, group, path, body, sensitive, clientId);
			}
		};
	}

	private static Executor thread(String name) {
		ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), task -> {
			Thread thread = new Thread(task, name);
			thread.setDaemon(true);
			return thread;
		});
		executor.allowCoreThreadTimeOut(true);
		return executor;
	}

	// ---------- can files be sent ----------

	/**
	 * Whether the paperclip shows. The first call asks the app once (a Cancel of nothing: an app from before 1.0.9 answers
	 * "bad request"); hidden until it answers. Also false once an upload came back {@code unavailable} (the server's routes
	 * aren't there). Render thread.
	 */
	public boolean canAttach(String playing) {
		Link l = link;
		if (l == null) {
			return false;
		}
		noteFriends(currentFriends());
		if (ability == Ability.UNKNOWN && clock.getAsLong() >= probeAfter) {
			ability = Ability.ASKING;
			String probe = UUID.randomUUID().toString();
			try {
				actions.execute(() -> {
					try {
						l.cancelUpload(playing, probe);
						if (ability == Ability.ASKING) {
							ability = Ability.YES;
						}
					} catch (LinkException e) {
						// Flint closed or busy: ask again next time; an app that doesn't know the action: never.
						if (e.unreachable()) {
							probeAfter = clock.getAsLong() + PROBE_RETRY_MILLIS;
							ability = Ability.UNKNOWN;
						} else {
							ability = unsupported(SocialLink.code(String.valueOf(e.getMessage()))) ? Ability.NO : Ability.YES;
						}
					} catch (RuntimeException e) {
						probeAfter = clock.getAsLong() + PROBE_RETRY_MILLIS;
						ability = Ability.UNKNOWN;
					}
				});
			} catch (RuntimeException e) {
				probeAfter = clock.getAsLong() + PROBE_RETRY_MILLIS;
				ability = Ability.UNKNOWN;
			}
		}
		return ability == Ability.YES;
	}

	public Ability ability() {
		return ability;
	}

	/** An answer that means "this app or server can't take files": an app before 1.0.9, or no routes on the server. */
	static boolean unsupported(@Nullable String code) {
		return code != null && switch (code) {
			case "badrequest", "bad_request", "unavailable", "not_configured", "unsupported", "unknown_action" -> true;
			default -> false;
		};
	}

	/** Takes a Friends state (its uploads; an {@code unavailable} one turns sending off). {@link #canAttach} and {@link #uploads} call it. */
	public void noteFriends(@Nullable Friends state) {
		if (state == null || state == friends) {
			return;
		}
		friends = state;
		for (Upload u : state.uploads()) {
			if ("failed".equals(u.state()) && "unavailable".equals(u.error())) {
				ability = Ability.NO;
			}
			local.remove(u.clientId());
		}
	}

	private static @Nullable Friends currentFriends() {
		FriendsClient client = FriendsClient.existing();
		return client == null ? null : client.friends();
	}

	// ---------- sending ----------

	/**
	 * The quick check the game makes before asking the app (the app and the server check again, by content): null when it may
	 * go, else {@code too_large}, {@code blocked_type}, {@code empty} or {@code unreadable}.
	 */
	public static @Nullable String check(Path file) {
		String name = file.getFileName() == null ? "" : file.getFileName().toString();
		String ext = extension(name);
		if (BLOCKED_EXTENSIONS.contains(ext) || !ALLOWED_EXTENSIONS.contains(ext)) {
			return "blocked_type";
		}
		long size;
		try {
			if (!Files.isRegularFile(file)) {
				return "unreadable";
			}
			size = Files.size(file);
		} catch (IOException | RuntimeException e) {
			return "unreadable";
		}
		return check(name, size);
	}

	/** {@link #check(Path)} by name and size. */
	public static @Nullable String check(String name, long size) {
		String ext = extension(name);
		if (BLOCKED_EXTENSIONS.contains(ext) || !ALLOWED_EXTENSIONS.contains(ext)) {
			return "blocked_type";
		}
		if (size <= 0) {
			return "empty";
		}
		return size > MAX_FILE ? "too_large" : null;
	}

	static String extension(String name) {
		int dot = name.lastIndexOf('.');
		return dot < 0 || dot == name.length() - 1 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
	}

	/**
	 * Sends {@code file} to friend {@code to} with {@code body} (may be empty): checked here first, then handed to the app,
	 * which uploads and sends it (its progress: {@link #uploads}). Answers the upload's client id, or null when it can't go
	 * ({@link #lastError}: the code; {@link #errorText} says it). Render thread.
	 */
	public @Nullable String send(String playing, String to, Path file, String body) {
		return send(playing, to, file, body, false);
	}

	/**
	 * {@link #send(String, String, Path, String)}, its caption marked {@code sensitive} (it looked private and the player sent it
	 * anyway: the friend sees it hidden until they choose Show, as a typed message).
	 */
	public @Nullable String send(String playing, String to, Path file, String body, boolean sensitive) {
		return start(playing, to, file, body, sensitive, false);
	}

	/** {@link #send} to group {@code group} (its progress: {@link #uploads} with the group's id). */
	public @Nullable String sendGroup(String playing, String group, Path file, String body) {
		return start(playing, group, file, body, false, true);
	}

	private @Nullable String start(String playing, String to, Path file, String body, boolean sensitive, boolean group) {
		lastError = null;
		Link l = link;
		if (l == null || ability == Ability.NO) {
			lastError = "unavailable";
			return null;
		}
		String refused = check(file);
		if (refused != null) {
			lastError = refused;
			return null;
		}
		String clientId = UUID.randomUUID().toString();
		String name = SocialLink.fileName(file.getFileName().toString());
		long size;
		try {
			size = Files.size(file);
		} catch (IOException e) {
			lastError = "unreadable";
			return null;
		}
		Local pending = new Local(clientId, to, name == null ? "file" : name, size, clock.getAsLong());
		local.put(clientId, pending);
		String path = file.toAbsolutePath().toString();
		try {
			actions.execute(() -> {
				try {
					if (group) {
						l.attachGroup(playing, to, path, body, sensitive, clientId);
					} else {
						l.attach(playing, to, path, body, sensitive, clientId);
					}
					pending.started = true;
				} catch (LinkException e) {
					String code = e.unreachable() ? "unreachable" : SocialLink.code(String.valueOf(e.getMessage()));
					if (unsupported(code) && !group) {
						ability = Ability.NO;
						code = "unavailable";
					}
					pending.fail(code, clock.getAsLong());
				} catch (RuntimeException e) {
					pending.fail("invalid", clock.getAsLong());
				}
			});
		} catch (RuntimeException e) {
			pending.fail("invalid", clock.getAsLong());
		}
		return clientId;
	}

	/** Why the last {@link #send} couldn't start (a code for {@link #errorText}), or null. */
	public @Nullable String lastError() {
		return lastError;
	}

	/** Stops a file on its way. */
	public void cancel(String playing, String clientId) {
		Link l = link;
		Local pending = local.get(clientId);
		if (pending != null) {
			pending.fail("cancelled", clock.getAsLong());
		}
		if (l == null) {
			return;
		}
		try {
			actions.execute(() -> {
				try {
					l.cancelUpload(playing, clientId);
				} catch (LinkException | RuntimeException e) {
					// It ended anyway, or Flint is gone with it.
				}
			});
		} catch (RuntimeException e) {
			// Nothing to stop then.
		}
	}

	/**
	 * The files on their way to friend {@code to} (and those that ended in the last 10 s), oldest first: the app's list, and the
	 * ones the game just started that it doesn't list yet. Render thread.
	 */
	public List<Upload> uploads(String to) {
		noteFriends(currentFriends());
		List<Upload> out = new ArrayList<>();
		Friends state = friends;
		if (state != null) {
			for (Upload u : state.uploads()) {
				if (u.to().equals(to)) {
					out.add(u);
				}
			}
		}
		long now = clock.getAsLong();
		for (Iterator<Local> it = local.values().iterator(); it.hasNext(); ) {
			Local l = it.next();
			long shown = l.failedAt > 0 ? FAILED_SHOWN_MILLIS : LOCAL_SHOWN_MILLIS;
			long since = l.failedAt > 0 ? l.failedAt : l.at;
			if (now - since > shown) {
				it.remove();
			} else if (l.to.equals(to)) {
				out.add(l.view());
			}
		}
		return out;
	}

	/** One the game started (before the app lists it). */
	static final class Local {
		final String clientId;
		final String to;
		final String name;
		final long size;
		final long at;
		volatile boolean started;
		volatile @Nullable String error;
		volatile long failedAt;

		Local(String clientId, String to, String name, long size, long at) {
			this.clientId = clientId;
			this.to = to;
			this.name = name;
			this.size = size;
			this.at = at;
		}

		void fail(String code, long now) {
			error = code;
			failedAt = now;
		}

		Upload view() {
			String e = error;
			return new Upload(clientId, to, name, size, 0, e == null ? "uploading" : "failed", e, -1);
		}
	}

	// ---------- receiving ----------

	/** A picture shown from a message or a screenshot: loading, ready (its texture) or failed. */
	public static final class Picture {
		private volatile @Nullable Pixels pixels;
		private volatile boolean failed;
		private volatile @Nullable String error;
		private @Nullable Texture texture;
		private int width;
		private int height;
		private static int uploads;

		/** Its texture once it has come (uploaded at the first call), else null. Render thread. */
		public @Nullable Texture texture() {
			if (texture == null) {
				Pixels ready = pixels;
				if (ready != null) {
					texture = Texture.upload("chat_files/" + (uploads++), ready.width(), ready.height(), ready.argb(), true);
					width = ready.width();
					height = ready.height();
					pixels = null;
				}
			}
			return texture;
		}

		public int width() {
			return width;
		}

		public int height() {
			return height;
		}

		public boolean failed() {
			return failed;
		}

		public boolean loading() {
			return !failed && texture == null;
		}

		/** Why it failed (attachment_not_found: "File no longer available"), or null. */
		public @Nullable String error() {
			return error;
		}

		void fail(String code) {
			error = code;
			failed = true;
		}

		void release() {
			if (texture != null) {
				texture.release();
				texture = null;
			}
		}
	}

	/**
	 * A message's picture, fitted into {@code maxW × maxH} pixels (a thumbnail, or the large view), fetched through the app the
	 * first time it is asked for. Render thread.
	 */
	public Picture picture(String playing, Attachment a, int maxW, int maxH) {
		String key = a.id() + "@" + maxW + "x" + maxH;
		Picture known = pictures.get(key);
		if (known != null) {
			return known;
		}
		Picture made = new Picture();
		put(key, made);
		Link l = link;
		if (a.deleted() || l == null) {
			made.fail(a.deleted() ? "attachment_not_found" : "unavailable");
			return made;
		}
		load(made, maxW, maxH, () -> Path.of(l.attachmentFile(playing, a.id()).path()));
		return made;
	}

	/** A screenshot's thumbnail, fitted into {@code maxW × maxH} pixels, read from the disk. Render thread. */
	public Picture thumb(Screenshots.Shot shot, int maxW, int maxH) {
		String key = "shot:" + shot.path() + "@" + shot.modified() + "@" + maxW + "x" + maxH;
		Picture known = pictures.get(key);
		if (known != null) {
			return known;
		}
		Picture made = new Picture();
		put(key, made);
		load(made, maxW, maxH, shot::path);
		return made;
	}

	private interface Where {
		Path path() throws LinkException;
	}

	private void load(Picture into, int maxW, int maxH, Where where) {
		try {
			downloads.execute(() -> {
				try {
					Path path = where.path();
					if (Files.size(path) > MAX_PICTURE_BYTES) {
						into.fail("too_large");
						return;
					}
					byte[] bytes;
					try (InputStream in = Files.newInputStream(path)) {
						bytes = in.readAllBytes();
					}
					Pixels decoded = Images.decode(bytes);
					if (decoded == null) {
						into.fail("unreadable");
						return;
					}
					into.pixels = com.flintclient.client.module.social.MenuArt.fitPixels(decoded, Math.max(1, maxW), Math.max(1, maxH));
				} catch (LinkException e) {
					into.fail(e.unreachable() ? "unreachable" : SocialLink.code(String.valueOf(e.getMessage())));
				} catch (IOException | RuntimeException | OutOfMemoryError e) {
					into.fail("unreadable");
				}
			});
		} catch (RuntimeException e) {
			into.fail("invalid");
		}
	}

	private void put(String key, Picture picture) {
		pictures.put(key, picture);
		Iterator<Map.Entry<String, Picture>> it = pictures.entrySet().iterator();
		while (pictures.size() > MAX_PICTURES && it.hasNext()) {
			it.next().getValue().release();
			it.remove();
		}
	}

	/** Frees every picture's texture (the Friends screen closed for good, or the game is leaving). Render thread. */
	public void releasePictures() {
		for (Picture p : pictures.values()) {
			p.release();
		}
		pictures.clear();
	}

	/** Saves a message's file into Downloads through the app (it shows it in the file manager). Render thread. */
	public void save(String playing, Attachment a) {
		Link l = link;
		if (l == null || a.deleted() || saving.containsKey(a.id())) {
			return;
		}
		saving.put(a.id(), "saving");
		try {
			actions.execute(() -> {
				try {
					saved.put(a.id(), l.saveAttachment(playing, a.id()));
					saving.remove(a.id());
				} catch (LinkException e) {
					saving.put(a.id(), e.unreachable() ? "unreachable" : SocialLink.code(String.valueOf(e.getMessage())));
				} catch (RuntimeException e) {
					saving.put(a.id(), "invalid");
				}
			});
		} catch (RuntimeException e) {
			saving.put(a.id(), "invalid");
		}
	}

	/** Where a file was saved this game, or null. */
	public @Nullable String savedPath(String id) {
		return saved.get(id);
	}

	/** "saving" while it saves, an error code when it couldn't, else null (not asked, or saved: {@link #savedPath}). */
	public @Nullable String saveState(String id) {
		return saving.get(id);
	}

	/** Lets a failed save be tried again. */
	public void clearSaveError(String id) {
		saving.remove(id);
	}

	/**
	 * Shows a file in the system's file manager (selected where the system can), or opens its folder. Pure JDK: Explorer on
	 * Windows, Finder on macOS, the desktop's opener elsewhere.
	 */
	public static void openFolder(Path file) {
		try {
			String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
			Path folder = Files.isDirectory(file) ? file : file.getParent();
			ProcessBuilder process;
			if (os.contains("win")) {
				process = Files.isRegularFile(file) ? new ProcessBuilder("explorer.exe", "/select,", file.toString()) : new ProcessBuilder("explorer.exe", folder.toString());
			} else if (os.contains("mac")) {
				process = Files.isRegularFile(file) ? new ProcessBuilder("open", "-R", file.toString()) : new ProcessBuilder("open", folder.toString());
			} else {
				process = new ProcessBuilder("xdg-open", folder.toString());
			}
			process.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
		} catch (IOException | RuntimeException e) {
			// No file manager to show it in: the path stays in the card.
		}
	}

	// ---------- words (the app's English, friends.files.*) ----------

	/** What a code means for the player (the contract's and the app's words). */
	public static String errorText(@Nullable String code) {
		if (code == null) {
			return "";
		}
		return switch (code) {
			case "too_large" -> "Files can be up to 5 MB.";
			case "blocked_type" -> "This file type can't be sent.";
			case "rate_limited" -> "Slow down, try again in a moment.";
			case "not_friends" -> "You can only send files to friends.";
			case "storage_error" -> "Couldn't upload. Try again.";
			case "attachment_not_found" -> "File no longer available.";
			case "unavailable", "badrequest", "not_configured" -> "Sending files isn't available yet.";
			case "unreadable" -> "Flint couldn't read that file.";
			case "empty" -> "This file is empty.";
			case "busy" -> "That file is already on its way.";
			case "expired", "unauthorized", "signed_out" -> "Sign in to Friends again in the Flint app.";
			case "unreachable" -> "Open the Flint app to send files.";
			case "offline" -> "You're offline. Try again.";
			case "cancelled" -> "Cancelled.";
			case "link_expired" -> "Couldn't load this file.";
			default -> "Couldn't upload. Try again.";
		};
	}

	/** The line under a resource pack (the app's trust note). */
	public static String packWarning() {
		return "Only open files from friends you trust.";
	}

	/** The line under a .zip (the contract's resource pack warning). */
	public static String zipWarning() {
		return "Resource packs can change how the game looks. Only install them from people you trust.";
	}

	public static String typeLabel(Attachment a) {
		return switch (a.kind()) {
			case "image" -> "Picture";
			case "video" -> "Video";
			case "text" -> "Text";
			case "schematic" -> "Schematic";
			case "resource_pack" -> "Resource pack";
			default -> "File";
		};
	}

	/** The list's preview for a file with no text ("Sent a picture"). */
	public static String sentLabel(@Nullable String kind) {
		return "image".equals(kind) ? "Sent a picture" : "video".equals(kind) ? "Sent a video" : "Sent a file";
	}

	/** A size for people: "512 B", "48 KB", "1.2 MB". */
	public static String size(long bytes) {
		if (bytes < 1024) {
			return Math.max(0, bytes) + " B";
		}
		if (bytes < 1024 * 1024) {
			return Math.round(bytes / 1024.0) + " KB";
		}
		double mb = bytes / (1024.0 * 1024.0);
		return (mb < 10 ? String.format(Locale.ROOT, "%.1f", mb) : String.valueOf(Math.round(mb))) + " MB";
	}
}

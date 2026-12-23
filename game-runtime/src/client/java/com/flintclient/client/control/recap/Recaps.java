package com.flintclient.client.control.recap;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.feature.clips.ClipInfo;
import com.flintclient.client.control.feature.clips.ClipLibrary;
import com.flintclient.client.control.feature.clips.ClipPlayer;
import com.flintclient.client.control.feature.clips.ClipService;
import com.flintclient.client.control.feature.clips.ClipSettings;
import com.flintclient.client.control.feature.clips.ClipStatus;
import com.flintclient.client.control.feature.clips.Clips;
import com.flintclient.client.control.model.ModuleRegistry;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.ClipMods.Recap;
import com.flintclient.client.render.NoticeCard;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.jspecify.annotations.Nullable;

/**
 * Recap's screens' way to the clips engine ({@link Clips#service()}). The library works without the engine too (on a line it
 * can't record on, or before the encoder is fetched): it is a folder of clips ({@link ClipLibrary}), which can be listed, deleted
 * and exported (a file copy) anywhere; only recording and playing need the engine. Nothing here blocks the caller: listing,
 * deleting and exporting run on Recap's own worker. Also hands the card's settings to the engine whenever they change
 * ({@link #sync}) and words sizes, lengths and dates for the screens. Platform-free.
 */
public final class Recaps {
	private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MMM d", Locale.ROOT);
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
	private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "Flint Recap library");
		t.setDaemon(true);
		t.setPriority(com.flintclient.client.perf.ThreadPriority.BACKGROUND);
		return t;
	});
	private static @Nullable ClipLibrary library;
	private static int syncedRevision = -1;
	private static @Nullable ModuleState syncedModule;
	private static @Nullable ClipService syncedService;

	private Recaps() {
	}

	/** Recap's settings on the profile in use. */
	public static ModuleState settings() {
		return ControlState.layout().module(ModuleRegistry.get(Recap.ID));
	}

	/** The engine, or null where clips can't be recorded or played (yet). */
	public static @Nullable ClipService engine() {
		return Clips.service();
	}

	/** The library's folder: {@code <gameDir>/flint/clips}. */
	public static Path root() {
		ClipService e = engine();
		if (e != null) {
			// The engine knows the game folder (the process's own folder may be another).
			Path exports = e.defaultExportDir().toAbsolutePath().normalize();
			if (exports.getParent() != null) {
				return exports.getParent();
			}
		}
		return Path.of("flint", "clips").toAbsolutePath().normalize();
	}

	private static synchronized ClipLibrary library() {
		ClipLibrary l = library;
		if (l == null || !l.root().equals(root())) {
			l = new ClipLibrary(root());
			library = l;
		}
		return l;
	}

	/** Where Export writes by default: Recap's own Exports folder. */
	public static Path defaultExportFolder() {
		ClipService e = engine();
		return e != null ? e.defaultExportDir() : library().defaultExportDir();
	}

	/** Where Export writes now: the setting's folder, or the default. */
	public static Path exportFolder() {
		return ExportPath.folder(settings().text(Recap.EXPORT_PATH), defaultExportFolder());
	}

	/** Whether the last moments are being kept now (the save key works). */
	public static boolean recording() {
		ClipService e = engine();
		if (e == null) {
			return false;
		}
		ClipStatus.State s = e.status().state();
		return s == ClipStatus.State.RECORDING || s == ClipStatus.State.SAVING;
	}

	/** Why clips can't be saved here now, or null when the save key works. */
	public static @Nullable String recordingNote() {
		ClipService e = engine();
		if (e == null) {
			String other = com.flintclient.client.ModConflicts.handledBy(com.flintclient.client.ModConflicts.RECAP);
			return other != null ? other : "Recording isn't on this Minecraft version yet";
		}
		ClipStatus s = e.status();
		return switch (s.state()) {
			case RECORDING, SAVING -> null;
			case OFF -> settings().enabled() ? "Starts when you're in a world" : "Recap is off";
			case STARTING -> "Starting the recorder…";
			case NO_ENCODER -> s.message().isEmpty() ? "Getting the video encoder ready" : s.message();
			case UNSUPPORTED -> s.message().isEmpty() ? "This graphics mode can't be recorded" : s.message();
			case PAUSED -> s.message().isEmpty() ? "Paused to keep your frame rate" : s.message();
			case ERROR -> s.message().isEmpty() ? "The recorder stopped" : s.message();
		};
	}

	/** Every clip, newest first, off the caller's thread. */
	public static CompletableFuture<List<ClipInfo>> list() {
		// Read here, not through the engine: its worker can be busy (starting the encoder, saving) and the library must open at once.
		return CompletableFuture.supplyAsync(() -> library().list(), WORKER);
	}

	/** Deletes a clip (its whole folder). */
	public static CompletableFuture<Void> delete(ClipInfo clip) {
		return CompletableFuture.runAsync(() -> {
			try {
				library().delete(clip.id());
			} catch (java.io.IOException ex) {
				throw new java.io.UncheckedIOException(ex);
			}
		}, WORKER);
	}

	/** Exports a clip as recorded: a file copy into the export folder (made when missing). Completes with the file. */
	public static CompletableFuture<Path> export(ClipInfo clip) {
		Path folder = exportFolder();
		// A copy of the finished MP4, on Recap's own worker (the engine's may be saving a clip).
		return CompletableFuture.supplyAsync(() -> {
			try {
				return ClipLibrary.export(clip, folder);
			} catch (java.io.IOException ex) {
				throw new java.io.UncheckedIOException(ex);
			}
		}, WORKER);
	}

	/** Opens a clip for the player (instant; it streams), or null when there is no engine to play it. */
	public static @Nullable ClipPlayer open(ClipInfo clip) {
		ClipService e = engine();
		if (e == null) {
			return null;
		}
		try {
			return e.open(clip.id());
		} catch (RuntimeException | LinkageError ex) {
			FlintLog.LOGGER.warn("Flint: Recap couldn't open clip {}", clip.id(), ex);
			return null;
		}
	}

	/** Runs {@code task} on Recap's worker (thumbnails, folders). */
	public static void background(Runnable task) {
		WORKER.execute(task);
	}

	/**
	 * Hands the card's settings to the engine when they changed (the card's switch, a slider, a pasted folder); cheap enough for
	 * every tick (a revision compare). Game thread.
	 */
	public static void sync() {
		ClipService e = engine();
		if (e == null) {
			return;
		}
		ModuleState module = settings();
		if (module == syncedModule && module.revision() == syncedRevision && e == syncedService) {
			return;
		}
		syncedModule = module;
		syncedRevision = module.revision();
		syncedService = e;
		ClipSettings want = Recap.settings(module);
		com.flintclient.client.control.feature.clips.RecapEngine.lighterWhileSharing = module.option(Recap.WHILE_SHARING) == 0;
		try {
			if (!want.equals(e.settings())) {
				e.apply(want);
			}
		} catch (RuntimeException | LinkageError ex) {
			FlintLog.LOGGER.warn("Flint: Recap couldn't apply its settings", ex);
		}
	}

	/**
	 * The Save clip key: keeps the last moments (the card's length) as a clip, off the game's thread, and says so through
	 * {@code notice} when the card's notice is on and Streamer Mode is off: Recap's card ({@code render.NoticeCard.Recap}) saying
	 * "Saving clip…" at once, then in its place "Clip saved" (its length and size) or "Clip not saved" and why. {@code notice} may
	 * be called off the game's thread. Game thread.
	 */
	public static void saveClip(java.util.function.Consumer<NoticeCard.Recap> notice) {
		ModuleState module = settings();
		boolean tell = module.bool(Recap.SAVED_NOTICE) && !streaming();
		ClipService e = engine();
		String why = recordingNote();
		if (e == null || why != null) {
			if (tell) {
				notice.accept(new NoticeCard.Recap(NoticeCard.Phase.OFF, "Recap isn't recording", why != null ? why
					: "Recording isn't on this Minecraft version yet"));
			}
			return;
		}
		int seconds = module.integer(Recap.LENGTH);
		if (tell) {
			notice.accept(saving(seconds));
		}
		try {
			e.saveLast(seconds).whenComplete((clip, error) -> {
				if (tell) {
					notice.accept(error != null || clip == null ? failed(error) : saved(clip.durationMs(), clip.sizeBytes()));
				}
			});
		} catch (RuntimeException | LinkageError ex) {
			FlintLog.LOGGER.warn("Flint: Recap couldn't save a clip", ex);
			if (tell) {
				notice.accept(failed(ex));
			}
		}
	}

	/** Recap's card while the last {@code seconds} are written. */
	public static NoticeCard.Recap saving(int seconds) {
		return new NoticeCard.Recap(NoticeCard.Phase.SAVING, "Saving clip…", "The last " + time(seconds * 1000L));
	}

	/** Recap's card for a kept clip: "Clip saved" over "0:30 · 14.2 MB". */
	public static NoticeCard.Recap saved(long durationMs, long sizeBytes) {
		return new NoticeCard.Recap(NoticeCard.Phase.SAVED, "Clip saved", time(durationMs) + " · " + size(sizeBytes));
	}

	/** Recap's card for a clip that wasn't kept, and why (the engine's words, or "Try again"). */
	public static NoticeCard.Recap failed(@Nullable Throwable error) {
		Throwable cause = error instanceof java.util.concurrent.CompletionException && error.getCause() != null ? error.getCause() : error;
		String why = cause != null && cause.getMessage() != null && !cause.getMessage().isBlank() ? cause.getMessage().strip() : "Try again";
		return new NoticeCard.Recap(NoticeCard.Phase.FAILED, "Clip not saved", why);
	}

	/** QA: Recap's card as {@code phase} (saving, saved, failed, off) would show it, without recording. */
	public static NoticeCard.Recap qaCard(String phase) {
		return switch (phase.toLowerCase(Locale.ROOT)) {
			case "saving" -> saving(30);
			case "failed" -> failed(new IllegalStateException("Not enough disk space"));
			case "off" -> new NoticeCard.Recap(NoticeCard.Phase.OFF, "Recap isn't recording", "Turn Recap on in " + com.flintclient.client.platform.MenuHost.menuRef());
			default -> saved(30_000, 14_200_000);
		};
	}

	/**
	 * Tells the engine the card reads the Save clip key (ModKeys on this line), so its own key hook stands down and a press saves
	 * once. Through the field by name: an engine without it watches nothing itself anyway.
	 */
	public static void claimSaveKey() {
		if (keyClaimed) {
			return;
		}
		keyClaimed = true;
		try {
			Clips.class.getField("keyHandledByUi").setBoolean(null, true);
		} catch (ReflectiveOperationException | RuntimeException e) {
			// This engine has no key hook of its own.
		}
	}

	private static boolean keyClaimed;

	/** Whether Streamer Mode is on (Recap's notices then stay off the screen). */
	private static boolean streaming() {
		return ControlState.layout().module(ModuleRegistry.get(com.flintclient.client.control.model.mods.StreamerMods.StreamerMode.ID)).enabled();
	}

	/** Opens {@code path}'s folder in the system's file browser, the file picked when it is one. Off the game's thread. */
	public static void reveal(Path path) {
		background(() -> {
			try {
				String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
				boolean file = java.nio.file.Files.isRegularFile(path);
				ProcessBuilder pb;
				if (os.contains("win")) {
					pb = file ? new ProcessBuilder("explorer.exe", "/select,", path.toString()) : new ProcessBuilder("explorer.exe", path.toString());
				} else if (os.contains("mac")) {
					pb = file ? new ProcessBuilder("open", "-R", path.toString()) : new ProcessBuilder("open", path.toString());
				} else {
					pb = new ProcessBuilder("xdg-open", (file ? path.getParent() : path).toString());
				}
				java.nio.file.Files.createDirectories(file ? path.getParent() : path);
				pb.start();
			} catch (java.io.IOException | RuntimeException ex) {
				FlintLog.LOGGER.warn("Flint: couldn't open {}", path, ex);
			}
		});
	}

	// ---------- words ----------

	/** {@code 0:07}, {@code 1:30}, {@code 12:05}: minutes and seconds. */
	public static String time(long millis) {
		long s = Math.max(0, millis) / 1000;
		return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
	}

	/** {@code 820 KB}, {@code 14.2 MB}, {@code 1.3 GB}. */
	public static String size(long bytes) {
		if (bytes < 1_000_000) {
			return Math.max(1, Math.round(bytes / 1000.0)) + " KB";
		}
		if (bytes < 1_000_000_000) {
			double mb = bytes / 1_000_000.0;
			return (mb < 100 ? String.format(Locale.ROOT, "%.1f", mb) : Long.toString(Math.round(mb))) + " MB";
		}
		return String.format(Locale.ROOT, "%.1f GB", bytes / 1_000_000_000.0);
	}

	/** {@code Today 14:05}, {@code Yesterday 09:12}, {@code Nov 3 18:40}. */
	public static String date(long millis, LocalDate today, ZoneId zone) {
		var at = Instant.ofEpochMilli(millis).atZone(zone);
		LocalDate day = at.toLocalDate();
		String when = day.equals(today) ? "Today" : day.equals(today.minusDays(1)) ? "Yesterday" : DAY.format(at);
		return when + " " + TIME.format(at);
	}

	public static String date(long millis) {
		return date(millis, LocalDate.now(), ZoneId.systemDefault());
	}

	/** A clip's name: its title, else when it was saved. */
	public static String title(ClipInfo clip) {
		return clip.title().isBlank() ? "Clip · " + date(clip.createdEpochMs()) : clip.title();
	}
}

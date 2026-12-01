package com.flintclient.client.control.feature.clips;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * Recap, Flint's instant replay: the shared engine behind {@link ClipService} (every Minecraft line), fed by the line's frame
 * grabber through {@link FrameIntake}. The render thread only does {@link #due}/{@link #submit}/{@link #frame} (no I/O, no
 * locks it can wait on); starting the encoder, saving, the library and export run on Recap's worker; encoding on the encoder
 * thread (FFmpeg in-process, hardware encoder first); the game's sound on the audio thread (Windows process loopback).
 */
public final class RecapEngine implements ClipService, FrameIntake {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private final ClipLibrary library;
	private final Path configFile;
	private final Path cacheDir;
	private final String minecraftVersion;
	private final Supplier<String> server;
	private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "Flint Recap");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY + 1);
		return t;
	});
	private final ExecutorService saver = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "Flint Recap save");
		t.setDaemon(true);
		t.setPriority(Thread.NORM_PRIORITY - 1);
		return t;
	});
	private final List<Consumer<Event>> listeners = new CopyOnWriteArrayList<>();
	private final List<SidecarWriter> sidecars = new CopyOnWriteArrayList<>();

	private volatile ClipSettings settings;
	private volatile ClipStatus status = ClipStatus.OFF;
	private volatile @Nullable FfLive live;
	private volatile @Nullable AudioCapture audio;
	private volatile boolean starting;
	private volatile boolean inWorld;
	private volatile boolean saving;
	private volatile @Nullable String unsupported;
	private volatile @Nullable String failed;
	private volatile int failures;
	private volatile long retryAfterNanos;
	// render thread state
	private int srcW;
	private int srcH;
	private int capW;
	private int capH;
	private long nextDue;
	// graceful degrade: the encoder can't keep up (capture frames dropped) -> a lighter tier, never the game's frames
	private volatile int degrade;
	/** The card's "While screen sharing": Lighter (true, the default) captures 30 FPS while a share or stream encodes; Keep quality never changes. */
	public static volatile boolean lighterWhileSharing = true;
	// a screen-share or streaming app encoding on the GPU (Discord Go Live, OBS...; never ShadowPlay): Recap captures 30 FPS meanwhile, same buffer
	private volatile boolean sharing;
	private volatile boolean shareChecking;
	private long shareCheckAt;
	private long checkAt;
	private long checkDropped;
	private long checkEncoded;
	private int strikes;
	private long stallSince;
	private long stallEncoded = -1;

	private RecapEngine(Path gameDir, Path configDir, String minecraftVersion, Supplier<String> server) {
		this.library = new ClipLibrary(gameDir.resolve("flint").resolve("clips"));
		this.configFile = configDir.resolve("recap.json");
		this.cacheDir = gameDir.resolve("flint").resolve("recap-natives");
		this.minecraftVersion = minecraftVersion;
		this.server = server;
		this.settings = readSettings(configFile);
	}

	/**
	 * Creates the engine and makes it {@link Clips#service()}. Cheap (reads one small file); FFmpeg is loaded on Recap's worker
	 * right away (in the background), and the encoder probed, so entering a world starts the buffer at once. {@code server} names where the player is ("singleplayer", an address, or "").
	 */
	public static RecapEngine install(Path gameDir, Path configDir, String minecraftVersion, Supplier<String> server) {
		RecapEngine engine = new RecapEngine(gameDir, configDir, minecraftVersion, server);
		Clips.install(engine);
		engine.worker.execute(() -> {
			try {
				ClipLibrary.deleteTree(engine.library.bufferDir());
			} catch (IOException e) {
				com.flintclient.client.FlintLog.LOGGER.debug("Recap: old buffer", e);
			}
			// FFmpeg loaded now, on Recap's worker at game start, so the first world (and the first save) never waits for it
			if (engine.settings.enabled()) {
				Natives.load(engine.cacheDir);
				// the JPEG writer the thumbnail needs (half a second the first time) is ready before the first save
				javax.imageio.ImageIO.getImageWritersByFormatName("jpg").hasNext();
				FfCodecs.pickQuietly(engine.settings.encoder());
			}
		});
		return engine;
	}

	// ------------------------------------------------------------------ QA (dev tours call these by name; never the UI)

	/** QA: the buffer's status, one line. */
	public static String qaStatus() {
		ClipService s = Clips.service();
		return s == null ? "no engine" : s.status().toString();
	}

	/** QA: turns the buffer on or off (settings saved as the card would). */
	public static String qaEnable(Boolean on) {
		ClipService s = Clips.service();
		if (s == null) {
			return "no engine";
		}
		ClipSettings c = s.settings();
		s.apply(new ClipSettings(on, c.lengthSeconds(), c.resolution(), c.fps(), c.quality(), c.encoder(), c.audio(), c.audioVolume(), c.exportPath()));
		return "enabled=" + on;
	}

	/** QA: capture size and fps ("P1080", "P2160", "NATIVE"...). */
	public static String qaVideo(String resolution, Integer fps) {
		ClipService s = Clips.service();
		if (s == null) {
			return "no engine";
		}
		ClipSettings c = s.settings();
		s.apply(new ClipSettings(c.enabled(), c.lengthSeconds(), ClipSettings.Resolution.valueOf(resolution), fps, c.quality(), c.encoder(), c.audio(),
			c.audioVolume(), c.exportPath()));
		return resolution + "@" + fps;
	}

	/** QA: clip length (10–120 s). */
	public static String qaLength(Integer seconds) {
		ClipService s = Clips.service();
		if (s == null) {
			return "no engine";
		}
		s.apply(s.settings().withLength(seconds));
		return "length " + s.settings().lengthSeconds();
	}

	/** QA: saves the last N seconds as the key does; the result is logged ("Recap: saved ..." or the failure). */
	public static String qaSave(Integer seconds) {
		ClipService s = Clips.service();
		if (s == null) {
			return "no engine";
		}
		long t0 = System.nanoTime();
		s.saveLast(seconds).whenComplete((clip, err) -> com.flintclient.client.FlintLog.LOGGER.info("Recap QA save: {} after {} ms",
			err == null ? clip.video() + " " + clip.durationMs() + " ms " + clip.sizeBytes() + " bytes audio=" + clip.hasAudio() : "FAILED " + err,
			(System.nanoTime() - t0) / 1_000_000L));
		return "saving " + seconds + " s";
	}

	// ------------------------------------------------------------------ line hooks

	/** Once per client tick (render or game thread): whether a world is open. Starts or stops the buffer accordingly. */
	public void tick(boolean worldOpen) {
		inWorld = worldOpen;
		FfLive l = live;
		boolean want = settings.enabled() && worldOpen && unsupported == null;
		if (want && l == null && !starting && System.nanoTime() >= retryAfterNanos && srcW > 0) {
			starting = true;
			int w = capW;
			int h = capH;
			worker.execute(() -> startLive(w, h));
		} else if (l != null && want && l.running()) {
			watchLoad(l);
			watchShare(l);
		} else if (l != null && (!want || !l.running())) {
			if (l.running()) {
				stopLive("no world or Recap off");
			} else {
				// the encoder died: report, retry later (a hardware encoder that failed is skipped next time)
				failed = l.error();
				failures++;
				retryAfterNanos = System.nanoTime() + Math.min(60, 5L * failures) * 1_000_000_000L;
				stopLive("the encoder died");
			}
		}
	}

	/** Every 5 s: when over a quarter of due frames were dropped three times in a row (after a 10 s warm-up), the buffer restarts one tier lighter. */
	private void watchLoad(FfLive l) {
		long now = System.nanoTime();
		// a stuck encoder (queue full, nothing encoded for 15 s): a fresh session at the same tier. Only a real hang: a slow or
		// starved encoder just drops the frames it can't take (counted) and keeps the buffer, since a restart throws the buffer away
		// (F8 then saves nothing) and starting NVENC again stalls the driver (multi-second frames); 3 s tripped on a busy PC.
		if (!l.hasRoom() && l.framesEncoded == stallEncoded) {
			if (stallSince == 0) {
				stallSince = now;
			} else if (now - stallSince > 15_000_000_000L) {
				com.flintclient.client.FlintLog.LOGGER.warn("Recap: the encoder stopped taking frames ({} encoded); starting it again", l.framesEncoded);
				stallSince = 0;
				checkAt = 0;
				srcW = -1;
				stopLive("watchdog: the encoder stopped taking frames");
				return;
			}
		} else {
			stallSince = 0;
			stallEncoded = l.framesEncoded;
		}
		// the first 10 s are the encoder's and the world's warm-up: not judged
		if (now - checkAt < 5_000_000_000L || now - l.startNanos < 10_000_000_000L) {
			return;
		}
		long dropped = l.dropped - checkDropped;
		long encoded = l.framesEncoded - checkEncoded;
		boolean fresh = checkAt == 0;
		checkAt = now;
		checkDropped = l.dropped;
		checkEncoded = l.framesEncoded;
		if (fresh || dropped + encoded < l.fps * 2L) {
			return;
		}
		strikes = dropped * 4 > dropped + encoded ? strikes + 1 : 0;
		if (strikes >= 3 && degrade < 3 && (l.holds.get() > 0 || l.ring.pinned())) {
			// a save is using this buffer (an F8 just now): the lighter tier waits until it is done, so a save never resets
			// the buffer under itself (the clip after a restart holds only the seconds since it)
			return;
		}
		if (strikes >= 3 && degrade < 3) {
			strikes = 0;
			degrade++;
			com.flintclient.client.FlintLog.LOGGER.info("Recap: the encoder can't keep up ({} of {} frames dropped); lighter tier {}", dropped, dropped + encoded,
				degrade);
			checkAt = 0;
			int[] size = srcW > 0 && srcH > 0 ? captureSize(effective().resolution(), srcW, srcH) : new int[] {-1, -1};
			if (size[0] != l.width || size[1] != l.height) {
				// a smaller size needs a new encoder session (the buffer restarts); a lower frame rate doesn't (cadence, same buffer)
				srcW = -1;
				stopLive("load: a lighter tier");
			}
		}
	}

	/**
	 * Every 5 s, on the worker (NVML is never called on the render thread): when the GPU runs an NVENC session besides Recap's
	 * own (a screen share or a stream), Recap captures 30 FPS on the same buffer (no restart, nothing lost), so the two encoders
	 * and their GPU copies don't compete at full rate; back to the card's frame rate once it ends. Unknown (no NVIDIA GPU / NVML / JNA) = no change.
	 */
	private void watchShare(FfLive l) {
		long now = System.nanoTime();
		if (shareChecking || now - shareCheckAt < 5_000_000_000L) {
			return;
		}
		shareCheckAt = now;
		shareChecking = true;
		worker.execute(() -> {
			try {
				int n = GpuEncoders.sharing();
				if (n < 0 || live != l) {
					return;
				}
				boolean other = n > 0 && lighterWhileSharing;
				if (other != sharing) {
					sharing = other;
					com.flintclient.client.FlintLog.LOGGER.info("Recap: {} ({} share/stream encoder sessions on the GPU); {}", other ? "a screen share is encoding" : "no screen share now", n,
						other ? "capturing 30 FPS meanwhile, same buffer" : "back to the card's frame rate, same buffer");
				}
			} finally {
				shareChecking = false;
			}
		});
	}

	/**
	 * The capture cadence cap in frames a second (0 = the session's own): tier 1 = 60, tier 3 or a screen share = 30. Applied in
	 * {@link #due} on the running session, so lowering the frame rate never restarts the buffer (the video just gets fewer frames).
	 */
	private int cadenceCap() {
		int d = degrade;
		return sharing || d >= 3 ? 30 : d >= 1 ? 60 : 0;
	}

	/** The settings with the degrade tier applied: 1 = at most 60 fps, 2 = at most 720p, 3 = 30 fps (a screen share: {@link #cadenceCap}). */
	private ClipSettings effective() {
		ClipSettings s = settings;
		int d = degrade;
		if (d == 0) {
			return s;
		}
		int fps = d >= 3 ? 30 : Math.min(s.fps(), 60);
		ClipSettings.Resolution r = d >= 2 && (s.resolution() == ClipSettings.Resolution.NATIVE || s.resolution().height > 720) ? ClipSettings.Resolution.P720
			: s.resolution();
		return new ClipSettings(s.enabled(), s.lengthSeconds(), r, fps, s.quality(), s.encoder(), s.audio(), s.audioVolume(), s.exportPath());
	}

	private void startLive(int w, int h) {
		try {
			setStatus(new ClipStatus(ClipStatus.State.STARTING, "", w, h, settings.fps(), 0, 0, ""));
			if (!Natives.load(cacheDir)) {
				setStatus(new ClipStatus(ClipStatus.State.NO_ENCODER, "", 0, 0, 0, 0, 0, Natives.problem()));
				retryAfterNanos = System.nanoTime() + 30_000_000_000L;
				return;
			}
			ClipSettings s = effective();
			String encoder = FfCodecs.pick(failures > 0 && failures < 3 ? ClipSettings.EncoderChoice.SOFTWARE : s.encoder());
			if (failures >= 3) {
				setStatus(new ClipStatus(ClipStatus.State.ERROR, "", 0, 0, 0, 0, 0, "Recap stopped: " + failed));
				retryAfterNanos = Long.MAX_VALUE;
				return;
			}
			if (encoder == null) {
				setStatus(new ClipStatus(ClipStatus.State.NO_ENCODER, "", 0, 0, 0, 0, 0, "No video encoder works on this computer."));
				retryAfterNanos = System.nanoTime() + 60_000_000_000L;
				return;
			}
			Path dir = library.bufferDir().resolve(Long.toString(System.currentTimeMillis()));
			FfLive l;
			try {
				l = FfLive.start(dir, w, h, s.fps(), encoder, s.quality().bitrate(w, h, s.fps()), s.audio(), s.lengthSeconds());
			} catch (Exception busy) {
				if (!FfCodecs.hardware(encoder) || !FfCodecs.opens("libx264")) {
					throw busy;
				}
				// the graphics card's encoder can be busy (its sessions are limited and shared with other programs): x264 now
				com.flintclient.client.FlintLog.LOGGER.warn("Recap: {} didn't start ({}); using x264", encoder, busy.toString());
				encoder = "libx264";
				ClipLibrary.deleteTree(dir);
				l = FfLive.start(dir, w, h, s.fps(), encoder, s.quality().bitrate(w, h, s.fps()), s.audio(), s.lengthSeconds());
			}
			l.keep(s.lengthSeconds(), s.audioVolume() / 100f);
			live = l;
			if (s.audio()) {
				startAudio(l);
			}
			com.flintclient.client.FlintLog.LOGGER.info("Recap: buffering {}x{} at {} fps with {}{}", w, h, s.fps(), encoder,
				s.audio() ? " (the game's sound starting beside it)" : " (no sound: off in settings)");
			setStatus(new ClipStatus(ClipStatus.State.RECORDING, FfCodecs.describe(encoder), w, h, s.fps(), 0, 0,
				degrade > 0 ? "Lowered to keep the game smooth." : ""));
		} catch (Throwable e) {
			com.flintclient.client.FlintLog.LOGGER.warn("Recap: couldn't start the buffer", e);
			failed = e.toString();
			failures++;
			retryAfterNanos = System.nanoTime() + 10_000_000_000L;
			setStatus(new ClipStatus(ClipStatus.State.ERROR, "", 0, 0, 0, 0, 0, "Recap couldn't start: " + e.getMessage()));
		} finally {
			starting = false;
		}
	}

	/**
	 * The game's sound, on its own thread: Windows can take seconds to open it on a busy computer, and the video buffers
	 * meanwhile (the clip's sound is silence until it starts). Tried up to five times, 5 s apart, each outcome logged.
	 */
	private void startAudio(FfLive l) {
		Thread t = new Thread(() -> {
			for (int attempt = 1; attempt <= 5 && live == l && l.running(); attempt++) {
				AudioCapture a = AudioCapture.forThisProcess(l::offerPcm);
				if (a != null) {
					if (live == l) {
						audio = a;
						com.flintclient.client.FlintLog.LOGGER.info("Recap: recording the game's sound (attempt {})", attempt);
					} else {
						a.close();
					}
					return;
				}
				com.flintclient.client.FlintLog.LOGGER.warn("Recap: the game's sound didn't start (attempt {} of 5): {}", attempt, AudioCapture.problem());
				try {
					Thread.sleep(5000);
				} catch (InterruptedException e) {
					return;
				}
			}
		}, "Flint Recap sound start");
		t.setDaemon(true);
		t.start();
	}

	/**
	 * Deletes a stopped buffer's folder once no save is using it (Recap turned off, or the world changed, right after an F8: the
	 * save still finishes from its segments). Waits up to two minutes on its own thread; the buffer is deleted then regardless.
	 */
	private static void deleteWhenFree(FfLive l) {
		Runnable delete = () -> {
			try {
				ClipLibrary.deleteTree(l.dir);
			} catch (IOException e) {
				com.flintclient.client.FlintLog.LOGGER.debug("Recap: buffer cleanup", e);
			}
		};
		if (l.holds.get() == 0 && !l.ring.pinned()) {
			delete.run();
			return;
		}
		Thread t = new Thread(() -> {
			long until = System.nanoTime() + 120_000_000_000L;
			while ((l.holds.get() > 0 || l.ring.pinned()) && System.nanoTime() < until) {
				try {
					Thread.sleep(250);
				} catch (InterruptedException e) {
					return;
				}
			}
			delete.run();
		}, "Flint Recap buffer cleanup");
		t.setDaemon(true);
		t.start();
	}

	private void stopLive(String why) {
		if (live != null) {
			com.flintclient.client.FlintLog.LOGGER.info("Recap: buffer stopped ({}, {} s held, {} saves pending)", why,
				Math.round(live.ring.held()), live.holds.get());
		}
		FfLive l = live;
		AudioCapture a = audio;
		live = null;
		audio = null;
		worker.execute(() -> {
			if (a != null) {
				a.close();
			}
			if (l != null) {
				l.close();
				deleteWhenFree(l);
			}
			if (live == null && !starting) {
				setStatus(ClipStatus.OFF);
			}
		});
	}

	// ------------------------------------------------------------------ FrameIntake (render thread)

	@Override
	public boolean due(long nowNanos, int sourceWidth, int sourceHeight) {
		if (sourceWidth != srcW || sourceHeight != srcH) {
			srcW = sourceWidth;
			srcH = sourceHeight;
			int[] size = captureSize(effective().resolution(), sourceWidth, sourceHeight);
			capW = size[0];
			capH = size[1];
		}
		FfLive l = live;
		if (l == null) {
			return false;
		}
		if (l.width != capW || l.height != capH) {
			// window resized: a new buffer at the new size
			if (!starting) {
				stopLive("window resized");
			}
			return false;
		}
		if (nowNanos < nextDue) {
			return false;
		}
		int cap = cadenceCap();
		long period = 1_000_000_000L / (cap > 0 && cap < l.fps ? cap : l.fps);
		nextDue = Math.max(nextDue + period, nowNanos - period / 2);
		if (!l.hasRoom()) {
			l.dropped++;
			return false;
		}
		return true;
	}

	/** Capture size: the chosen height (never above the window, at most 2160), the window's aspect, even numbers. */
	static int[] captureSize(ClipSettings.Resolution r, int sw, int sh) {
		int target = r == ClipSettings.Resolution.NATIVE ? Math.min(sh, 2160) : Math.min(r.height, sh);
		int h = Math.max(2, target & ~1);
		int w = Math.max(2, (int) Math.round(sw * (h / (double) sh)) & ~1);
		return new int[] {w, h};
	}

	@Override
	public int width() {
		return capW;
	}

	@Override
	public int height() {
		return capH;
	}

	@Override
	public void submit(ByteBuffer rgba, int width, int height, boolean bottomUp, long captureNanos, Runnable release) {
		FfLive l = live;
		if (l == null || l.width != width || l.height != height || !l.offer(new FfLive.VFrame(rgba, width, height, bottomUp, captureNanos, release))) {
			release.run();
		}
	}

	@Override
	public void unsupported(String why) {
		if (unsupported == null) {
			unsupported = why;
			com.flintclient.client.FlintLog.LOGGER.warn("Recap: capture isn't available here: {}", why);
			setStatus(new ClipStatus(ClipStatus.State.UNSUPPORTED, "", 0, 0, 0, 0, 0, why));
		}
	}

	// ------------------------------------------------------------------ ClipService

	@Override
	public ClipSettings settings() {
		return settings;
	}

	@Override
	public void apply(ClipSettings next) {
		ClipSettings n = next.normalized();
		ClipSettings old = settings;
		settings = n;
		degrade = 0;
		strikes = 0;
		srcW = -1;
		FfLive l = live;
		if (l != null) {
			l.keep(n.lengthSeconds(), n.audioVolume() / 100f);
			boolean restart = old.resolution() != n.resolution() || old.fps() != n.fps() || old.quality() != n.quality()
				|| old.encoder() != n.encoder() || old.audio() != n.audio() || !n.enabled();
			if (restart) {
				failures = 0;
				stopLive("settings changed");
			}
		}
		worker.execute(() -> writeSettings(configFile, n));
	}

	@Override
	public ClipStatus status() {
		ClipStatus s = status;
		FfLive l = live;
		if (l != null && s.state() == ClipStatus.State.RECORDING || l != null && s.state() == ClipStatus.State.SAVING) {
			return new ClipStatus(saving ? ClipStatus.State.SAVING : ClipStatus.State.RECORDING, s.encoderName(), l.width, l.height, l.fps,
				Math.round(Math.min(l.ring.held(), settings.lengthSeconds()) * 1000), l.dropped, s.message());
		}
		return s;
	}

	@Override
	public CompletableFuture<ClipInfo> saveLast(int seconds) {
		FfLive l = live;
		if (l == null) {
			ClipStatus s = status;
			String why = s.message().isEmpty() ? "Recap isn't recording right now." : s.message();
			fire(new Event(Event.Kind.SAVE_FAILED, null, s));
			return CompletableFuture.failedFuture(new IllegalStateException(why));
		}
		long pressed = System.nanoTime();
		long pressedEpoch = System.currentTimeMillis();
		// the picture of the moment the key went down (at most a second old), not of what's on screen when the save ends
		int[] thumbPx = l.thumb();
		int thumbW = l.thumbWidth();
		int thumbH = l.thumbHeight();
		int len = Math.max(ClipSettings.MIN_LENGTH, Math.min(ClipSettings.MAX_LENGTH, seconds));
		l.holds.incrementAndGet();
		saving = true;
		return CompletableFuture.supplyAsync(() -> {
			try {
				return save(l, pressed, pressedEpoch, len, thumbPx, thumbW, thumbH);
			} catch (IOException e) {
				throw new java.util.concurrent.CompletionException(e);
			} finally {
				l.holds.decrementAndGet();
				saving = false;
			}
		}, saver).whenComplete((clip, error) -> {
			if (error != null) {
				com.flintclient.client.FlintLog.LOGGER.warn("Recap: saving a clip failed", error);
				fire(new Event(Event.Kind.SAVE_FAILED, null, status()));
			} else {
				fire(new Event(Event.Kind.SAVED, clip, status()));
			}
		});
	}

	private ClipInfo save(FfLive l, long pressedNanos, long pressedEpoch, int len, int @Nullable [] thumbPx, int thumbW, int thumbH)
		throws IOException {
		double to = l.videoSeconds(pressedNanos);
		double from = Math.max(0, to - len);
		long deadline = System.nanoTime() + 3_000_000_000L;
		// the segment holding "now" is finished at the next keyframe (within a second)
		while (l.ring.end() < to - 0.05 && System.nanoTime() < deadline && l.running()) {
			try {
				Thread.sleep(50);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				break;
			}
			l.index();
		}
		l.index();
		long waited = System.nanoTime();
		to = Math.min(to, l.ring.end());
		// Pinned until this save is done: a second save (a second F8 mid-save) and the pruning can't take them away.
		List<SegmentRing.Segment> picked = l.ring.pickAndPin(from, to);
		if (picked.isEmpty()) {
			throw new IOException("Nothing recorded yet");
		}
		try {
			return saveJoined(l, picked, pressedNanos, pressedEpoch, to, waited, thumbPx, thumbW, thumbH);
		} finally {
			l.ring.unpin(picked);
		}
	}

	private ClipInfo saveJoined(FfLive l, List<SegmentRing.Segment> picked, long pressedNanos, long pressedEpoch, double to, long waited,
		int @Nullable [] thumbPx, int thumbW, int thumbH) throws IOException {
		Path folder = library.newClipFolder(pressedEpoch);
		try {
			// the clip ends at the key press: frames the last segment holds after it are left out
			FfSave.Joined joined = FfSave.join(picked, l.dir, folder.resolve(ClipLibrary.VIDEO), to);
			long joinedAt = System.nanoTime();
			long startEpoch = l.startEpochMs + Math.round(joined.start() * 1000);
			long endEpoch = l.startEpochMs + Math.round(joined.end() * 1000);
			writeThumb(thumbPx, thumbW, thumbH, folder.resolve(ClipLibrary.THUMB));
			long thumbAt = System.nanoTime();
			ClipLibrary.writeMeta(folder, new ClipLibrary.Meta("", endEpoch, startEpoch, endEpoch - startEpoch, joined.width(), joined.height(), l.fps,
				joined.audio(), minecraftVersion, safeServer(), l.encoder));
			for (SidecarWriter w : sidecars) {
				try {
					w.write(folder, startEpoch, endEpoch);
				} catch (Exception e) {
					com.flintclient.client.FlintLog.LOGGER.warn("Recap: a sidecar writer failed", e);
				}
			}
			long sidecarsAt = System.nanoTime();
			ClipInfo info = ClipLibrary.read(folder);
			if (info == null) {
				throw new IOException("the saved clip can't be read back");
			}
			com.flintclient.client.FlintLog.LOGGER.info("Recap: saved {} ({} ms, {} segments, {} bytes) in {} ms: segment close {} ms, join {} ms, thumbnail {} ms, meta+sidecars {} ms",
				info.id(), info.durationMs(), picked.size(), info.sizeBytes(), (System.nanoTime() - pressedNanos) / 1_000_000L,
				(waited - pressedNanos) / 1_000_000L, (joinedAt - waited) / 1_000_000L, (thumbAt - joinedAt) / 1_000_000L, (sidecarsAt - thumbAt) / 1_000_000L);
			return info;
		} catch (IOException | RuntimeException e) {
			ClipLibrary.deleteTree(folder);
			throw e;
		}
	}

	private String safeServer() {
		try {
			String s = server.get();
			return s == null ? "" : s;
		} catch (RuntimeException e) {
			return "";
		}
	}

	private static void writeThumb(int @Nullable [] px, int tw, int th, Path out) {
		if (px == null) {
			return;
		}
		try {
			BufferedImage img = new BufferedImage(tw, th, BufferedImage.TYPE_INT_RGB);
			img.setRGB(0, 0, tw, th, px, 0, tw);
			javax.imageio.ImageIO.write(img, "jpg", out.toFile());
		} catch (IOException | RuntimeException | LinkageError e) {
			com.flintclient.client.FlintLog.LOGGER.debug("Recap: thumbnail", e);
		}
	}

	@Override
	public CompletableFuture<List<ClipInfo>> list() {
		return CompletableFuture.supplyAsync(library::list, worker);
	}

	@Override
	public @Nullable ClipInfo find(String id) {
		return library.find(id);
	}

	@Override
	public CompletableFuture<ClipInfo> rename(String id, String title) {
		return CompletableFuture.supplyAsync(() -> {
			try {
				ClipInfo c = library.rename(id, title);
				if (c == null) {
					throw new IllegalArgumentException("no clip " + id);
				}
				fire(new Event(Event.Kind.RENAMED, c, status()));
				return c;
			} catch (IOException e) {
				throw new java.util.concurrent.CompletionException(e);
			}
		}, worker);
	}

	@Override
	public CompletableFuture<Void> delete(String id) {
		return CompletableFuture.runAsync(() -> {
			ClipInfo c = library.find(id);
			try {
				if (library.delete(id)) {
					fire(new Event(Event.Kind.DELETED, c, status()));
				}
			} catch (IOException e) {
				throw new java.util.concurrent.CompletionException(e);
			}
		}, worker);
	}

	@Override
	public Runnable addListener(Consumer<Event> listener) {
		listeners.add(listener);
		return () -> listeners.remove(listener);
	}

	private void fire(Event e) {
		for (Consumer<Event> l : listeners) {
			try {
				l.accept(e);
			} catch (RuntimeException ex) {
				com.flintclient.client.FlintLog.LOGGER.debug("Recap: listener", ex);
			}
		}
	}

	private void setStatus(ClipStatus s) {
		status = s;
		fire(new Event(Event.Kind.STATUS, null, s));
	}

	@Override
	public Path exportDir() {
		return library.exportDir(settings.exportPath());
	}

	@Override
	public Path defaultExportDir() {
		return library.defaultExportDir();
	}

	@Override
	public CompletableFuture<Path> export(String id, @Nullable Path folder) {
		Path to = folder != null ? folder : exportDir();
		// its own thread: a big copy never waits behind a save, and a save never waits behind it
		return CompletableFuture.supplyAsync(() -> {
			ClipInfo c = library.find(id);
			if (c == null) {
				throw new IllegalArgumentException("no clip " + id);
			}
			try {
				return ClipLibrary.export(c, to);
			} catch (IOException e) {
				throw new java.util.concurrent.CompletionException(e);
			}
		});
	}

	@Override
	public ClipPlayer open(String id) {
		ClipInfo c = library.find(id);
		if (c == null) {
			throw new IllegalArgumentException("no clip " + id);
		}
		if (!Natives.load(cacheDir)) {
			throw new IllegalStateException(Natives.problem());
		}
		return new FfPlayer(c);
	}

	@Override
	public FrameSink beginFrames(FrameSink.Spec spec) {
		if (!Natives.load(cacheDir)) {
			throw new IllegalStateException(Natives.problem());
		}
		FfLive l = live;
		String encoder = l != null ? l.encoder : FfCodecs.pick(settings.encoder());
		if (encoder == null) {
			throw new IllegalStateException("No video encoder works on this computer.");
		}
		return new FfSink(spec, encoder);
	}

	@Override
	public void addSidecarWriter(SidecarWriter writer) {
		sidecars.add(writer);
	}

	// ------------------------------------------------------------------ settings file

	static ClipSettings readSettings(Path file) {
		ClipSettings d = ClipSettings.defaults();
		try {
			if (!Files.isRegularFile(file)) {
				return d;
			}
			com.google.gson.JsonObject o = com.google.gson.JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
			return new ClipSettings(bool(o, "enabled", d.enabled()), integer(o, "lengthSeconds", d.lengthSeconds()),
				parse(ClipSettings.Resolution.class, string(o, "resolution"), d.resolution()), integer(o, "fps", d.fps()),
				parse(ClipSettings.Quality.class, string(o, "quality"), d.quality()), parse(ClipSettings.EncoderChoice.class, string(o, "encoder"), d.encoder()),
				bool(o, "audio", d.audio()), integer(o, "audioVolume", d.audioVolume()), string(o, "exportPath") == null ? "" : string(o, "exportPath"))
				.normalized();
		} catch (IOException | RuntimeException e) {
			return d;
		}
	}

	private static @Nullable String string(com.google.gson.JsonObject o, String k) {
		return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : null;
	}

	private static boolean bool(com.google.gson.JsonObject o, String k, boolean d) {
		return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsBoolean() : d;
	}

	private static int integer(com.google.gson.JsonObject o, String k, int d) {
		return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsInt() : d;
	}
	private static <E extends Enum<E>> E parse(Class<E> type, @Nullable String name, E fallback) {
		if (name == null) {
			return fallback;
		}
		try {
			return Enum.valueOf(type, name);
		} catch (IllegalArgumentException e) {
			return fallback;
		}
	}

	static void writeSettings(Path file, ClipSettings s) {
		try {
			Files.createDirectories(file.getParent());
			com.google.gson.JsonObject o = new com.google.gson.JsonObject();
			o.addProperty("enabled", s.enabled());
			o.addProperty("lengthSeconds", s.lengthSeconds());
			o.addProperty("resolution", s.resolution().name());
			o.addProperty("fps", s.fps());
			o.addProperty("quality", s.quality().name());
			o.addProperty("encoder", s.encoder().name());
			o.addProperty("audio", s.audio());
			o.addProperty("audioVolume", s.audioVolume());
			o.addProperty("exportPath", s.exportPath());
			Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
			Files.writeString(tmp, GSON.toJson(o), StandardCharsets.UTF_8);
			Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException | RuntimeException e) {
			com.flintclient.client.FlintLog.LOGGER.warn("Recap: couldn't save settings", e);
		}
	}
}

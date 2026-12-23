package com.flintclient.client.control.feature;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.store.AssetCache;
import com.flintclient.client.control.store.CapeAnimation;
import com.flintclient.client.control.store.StoreCosmeticsClient;
import com.flintclient.client.control.store.StoreCosmeticsClient.Asset;
import com.flintclient.client.control.store.StoreCosmeticsClient.Lookup;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * The capes players equipped in the Flint Store, for the players this game draws: what the Store's public lookup answers for
 * each of them ({@link StoreCosmeticsClient}), the texture downloaded, checked and uploaded, and nothing else. Equipping
 * happens in the launcher; the game holds no Store token and nothing on this computer (a file, a setting) can make a cape
 * appear: only the Store's answer for that player, now or within {@link #STALE_NANOS} of its last answer while it can't be
 * reached.
 *
 * <ul>
 * <li>Lookups: the players {@link #update} is given (yours first, then the nearest), up to {@link StoreCosmeticsClient#MAX_BATCH}
 * per request and one request at a time, at most one a {@link #MIN_INTERVAL_NANOS}; a newly seen player waits
 * {@link #DEBOUNCE_NANOS} so players arriving together share one request. Only version-4 UUIDs (Mojang accounts) are asked
 * about: offline-mode players and server NPCs are never sent. On an offline-mode server, a player is drawn under the server's
 * name-based UUID but looked up as their account when {@link OfflineIdentities} knows it (you always; another player once
 * Flint proves that account is playing): {@link #alias}.</li>
 * <li>An answer is kept for the Store's {@code max-age} (bounded to {@link #MIN_FRESH_NANOS}–{@link #MAX_FRESH_NANOS}), then
 * asked again. A player the answer leaves out wears nothing: an unequipped or revoked cape goes at the next refresh.</li>
 * <li>A failed lookup (offline, 429, 5xx, a malformed answer) keeps what was known and waits (Retry-After when given, else
 * doubling from {@link #RETRY_NANOS} to {@link #MAX_RETRY_NANOS}); an answer older than {@link #STALE_NANOS} is dropped.</li>
 * <li>Assets: loaded on one low-priority thread from Flint's shared disk cache ({@link AssetCache}: by SHA-256, rehashed on
 * every read, shared with the launcher and every profile) or downloaded from an address {@code StoreEndpoint} allows (Flint's
 * CDN first when the Store names it, else or when that fails the Store's storage), checked against the Store's SHA-256 and size, decoded by {@link CapePng} within the
 * cape limits, then uploaded on the game's thread ({@link #upload}). At most {@link #MAX_TEXTURES} textures and
 * {@link #MAX_TEXELS} texels; a texture nobody in view wears is released after {@link #RELEASE_NANOS}.</li>
 * <li>A player whose cape changes keeps the one shown until the new one is up (its texture uploaded), then switches in one
 * frame: never Minecraft's cape (or none) in between. Taking a cape off, or one that can't be loaded, shows Minecraft's at
 * once.</li>
 * <li>Your own pick in Flint's Cosmetics window ({@link CapeChoices}) is on you at once, from the picture the Flint app
 * checked, while the Store answers: refused, what the Store last said comes back; accepted, it stays until the Store's
 * public answer agrees (or {@link #CONFIRMED_HOLD_NANOS} at most), so a cape never goes back and forth on the way.</li>
 * <li>Animated capes ({@link CapeAnimation}): the poster first, exactly as a static cape; once it is up, the strips, one per
 * loader task (a poster asked for meanwhile doesn't wait for a whole animation), each cached and checked like a texture,
 * decoded and cut into frames ({@link CapeFrames}: at their own scale, 32 px per unit for an HD cape, and
 * {@link CapeFrames#MAX_BYTES} a cape, all frames together at most {@link #MAX_FRAME_BYTES}; past that, capes nobody in view
 * wears are dropped, least recently worn first, other players' before yours, and a cape that still doesn't fit keeps its
 * poster until there is room). One texture per animation, shared by
 * everyone wearing it: the poster's own when the frames are its size. {@link #animate} writes a frame into it only when the
 * wall clock moved to another frame, and only for capes drawn in the last second. A strip that fails its checks leaves the
 * poster, retried like a texture. Other players' capes play the full strips too, as yours does, while the frames budget has
 * room for them beside one cape of yours ({@link #full}); only past that does another player's cape play the Store's card
 * preview of the animation ({@link CapeAnimation#preview}: the same frames and timing, smaller).</li>
 * </ul>
 *
 * <p>{@link #update}, {@link #upload} and {@link #animate} run on the game's thread (Minecraft's render thread); {@link #texture}
 * may be called from any thread (it reads an immutable snapshot). Pure Java: the textures themselves are the engine's
 * ({@link Textures}).
 */
public final class StoreCapes<T> {
	static final long DEBOUNCE_NANOS = TimeUnit.MILLISECONDS.toNanos(750);
	static final long MIN_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(1);
	static final long DEFAULT_FRESH_NANOS = TimeUnit.SECONDS.toNanos(60);
	static final long MIN_FRESH_NANOS = TimeUnit.SECONDS.toNanos(15);
	/**
	 * The launcher's signal (something was equipped) asks about you again at most this often: it comes only when the Store
	 * accepted a change, so as often as lookups may go ({@link #MIN_INTERVAL_NANOS}).
	 */
	static final long SIGNAL_NANOS = TimeUnit.SECONDS.toNanos(1);
	static final long MAX_FRESH_NANOS = TimeUnit.MINUTES.toNanos(10);
	/** Entries this close to their refresh go along with a request that is being sent anyway. */
	static final long AHEAD_NANOS = TimeUnit.SECONDS.toNanos(5);
	/**
	 * With room left, answers at least this old go along with a request that is being sent anyway (a newcomer, your own
	 * refresh): a cape changed near you shows sooner, for no request more.
	 */
	static final long PIGGYBACK_NANOS = TimeUnit.SECONDS.toNanos(20);
	/** Your pick in the Cosmetics window, while the Store hasn't said whether it took it: it goes after this long. */
	static final long PENDING_HOLD_NANOS = TimeUnit.SECONDS.toNanos(45);
	/** Your pick the Store accepted stays at most this long for the Store's public answer to agree; then that answer stands. */
	static final long CONFIRMED_HOLD_NANOS = TimeUnit.SECONDS.toNanos(15);
	static final long STALE_NANOS = TimeUnit.MINUTES.toNanos(30);
	/** A player out of view this long is forgotten (asked again if they come back). */
	static final long FORGET_NANOS = TimeUnit.MINUTES.toNanos(5);
	static final long RETRY_NANOS = TimeUnit.SECONDS.toNanos(30);
	static final long MAX_RETRY_NANOS = TimeUnit.MINUTES.toNanos(10);
	/** The longest Retry-After honoured as given. */
	static final long MAX_RETRY_AFTER_NANOS = TimeUnit.HOURS.toNanos(1);
	static final long ASSET_RETRY_NANOS = TimeUnit.MINUTES.toNanos(1);
	/** An asset that failed its checks isn't tried again for this long. */
	static final long ASSET_REFUSED_NANOS = TimeUnit.MINUTES.toNanos(30);
	static final long RELEASE_NANOS = TimeUnit.MINUTES.toNanos(2);
	static final int MAX_TEXTURES = 64;
	/** 256 MiB of RGBA (GPU memory): thirty-two 2048×1024 HD capes, or thousands of 64×32 ones. */
	static final long MAX_TEXELS = 64L * 1024 * 1024;
	/**
	 * QA's before/after for bug 8 (1.0.9, capes blurry again): {@code -Dflint.qa.capes108=true} keeps one cape's frames within
	 * 1.0.8's 96 MiB (an HD animation of 66 frames or more worn at 16 px per unit) and makes HD capes' sampler without the
	 * level-of-detail bias on Vulkan, as 1.0.8 did.
	 */
	public static final boolean QA_108 = Boolean.getBoolean("flint.qa.capes108");
	/**
	 * Every animated cape's frames together (the Java heap): 256 MiB with the game's usual 4 GiB heap (an eighth of a smaller
	 * heap), never below 96 MiB ({@link CapeFrames#MAX_BYTES_108}).
	 */
	static final long MAX_FRAME_BYTES = Math.max(CapeFrames.MAX_BYTES_108, Math.min(256L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 8));
	/**
	 * What one cape's frames may take: {@link CapeFrames#MAX_BYTES} (the longest HD animation at its own 32 px per unit) within
	 * {@link #MAX_FRAME_BYTES}, so your own HD cape plays at full resolution whatever its length on the usual heap, and is
	 * halved only where the heap is small (as every long one was before 1.0.9).
	 */
	static final long MAX_CAPE_FRAME_BYTES = QA_108 ? CapeFrames.MAX_BYTES_108 : Math.min(CapeFrames.MAX_BYTES, MAX_FRAME_BYTES);
	/** An animation not drawn for this long isn't advanced (its texture keeps the frame it had). */
	static final long DRAWN_MILLIS = 1000;
	static final int MAX_PLAYERS = 400;
	private static final long NEVER = Long.MIN_VALUE / 4;

	/** The engine's textures: uploaded, written and released on the game's thread. */
	public interface Textures<T> {
		/** A {@code width × height} texture of {@code argb} pixels (row by row), named {@code name} (lowercase, [a-z0-9/._-]). */
		T upload(String name, int width, int height, int[] argb);

		/**
		 * {@link #upload(String, int, int, int[])}, magnified smoothly when {@code smooth} (HD art, {@link CapeSampling}) or as crisp
		 * squares (pixel art). Default: as {@link #upload(String, int, int, int[])} (an engine without the choice).
		 */
		default T upload(String name, int width, int height, int[] argb, boolean smooth) {
			return upload(name, width, height, argb);
		}

		/**
		 * Writes {@code width × height} pixels (row by row, in {@link #frameLayout}) at the top left of {@code texture} (one of
		 * {@link #upload}'s, at least that large), uploading only that rectangle: an animated cape's frame.
		 */
		void write(T texture, int[] pixels, int width, int height);

		/**
		 * One animated frame kept on the GPU ({@code pixels} as {@link #prepare} made them, {@code width × height}, with as many
		 * levels as {@code into}, the cape texture it will be shown in): uploaded once, at the frame's first showing, so every
		 * change after that is a copy on the GPU ({@link #show}) instead of uploading the whole frame and its levels from the
		 * render thread (1.5-3 ms each, measured). Null: this engine or GPU can't (frames are then {@link #write written}).
		 */
		default @Nullable T uploadFrame(String name, int[] pixels, int width, int height, T into) {
			return null;
		}

		/**
		 * Copies a frame {@link #uploadFrame} made into the top left of {@code into} (every level, {@code width × height} at the
		 * top), on the GPU: what {@link #write} with that frame's pixels would have written.
		 */
		default void show(T frame, T into, int width, int height) {
			throw new UnsupportedOperationException("no GPU frames on this engine");
		}

		void release(T texture);

		/**
		 * On the loader thread, once per animated frame ({@code width × height} pixels in {@link #frameLayout}): what
		 * {@link #write} is later given for it. An engine whose cape textures have mipmaps appends the frame's smaller levels
		 * here, so a frame change on the game's thread is a copy and an upload, with no CPU downscale (a third more memory per
		 * frame). Default: the frame as it is.
		 */
		default int[] prepare(int[] frame, int width, int height) {
			return frame;
		}

		/**
		 * On the loader thread, once per still cape (its poster, {@code width × height} {@code argb} pixels): what
		 * {@link #uploadPrepared} is later given, so the game's thread only copies and uploads (the layout change and the mipmap
		 * levels of a 1024 × 512 poster took the render thread several milliseconds per cape when players came into view).
		 * Null (the default): this engine uploads from the pixels themselves ({@link #upload}).
		 */
		default int @Nullable [] prepareStill(int[] argb, int width, int height) {
			return null;
		}

		/** A texture from {@link #prepareStill}'s pixels, as {@link #upload(String, int, int, int[], boolean)} makes from the argb. */
		default T uploadPrepared(String name, int width, int height, int[] prepared, boolean smooth) {
			throw new UnsupportedOperationException("no prepared stills on this engine");
		}

		/** The layout {@link #write} takes: frames are kept in it, so showing one is a copy. */
		default CapeFrames.Layout frameLayout() {
			return CapeFrames.Layout.ARGB;
		}

		/**
		 * A transparent {@code width × height} texture for the Cosmetics window's preview player only ({@link #preview}): no
		 * mipmaps, sampled with linear filtering, clamped, rewritten with {@link #writePreview}. Null: this engine has none (the
		 * preview then draws the worn texture).
		 */
		default @Nullable T uploadPreview(String name, int width, int height) {
			return null;
		}

		/** Writes {@code pixels} ({@link #frameLayout}) at the top left of a texture {@link #uploadPreview} made. */
		default void writePreview(T texture, int[] pixels, int width, int height) {
			write(texture, pixels, width, height);
		}
	}

	private static final class Entry<T> {
		@Nullable Asset cape;
		/** Answered by the Store at least once (and not dropped as stale since). */
		boolean known;
		long firstSeen;
		long fetchedAt = NEVER;
		long freshUntil = NEVER;
		long lastWanted;
		int mark;
		/** What this player is drawn with now: kept while the cape they change to loads. */
		@Nullable Loaded<T> showing;
		/** Your own pick in the Cosmetics window, shown over the Store's answer until the Store settles it. */
		@Nullable Choice<T> choice;
		/** You (the player this game is): an animated cape plays its full strips. */
		boolean self;
		/** Whether their animated cape plays its full strips ({@link #full}): yours always, anyone else's while there is room. */
		boolean full = true;
	}

	/** A pick from the Cosmetics window ({@link CapeChoices}). */
	private static final class Choice<T> {
		final long serial;
		/** None: no Flint cape. */
		final boolean none;
		final @Nullable String sha256;
		/** Its texture (null: None, or its picture isn't here). */
		final @Nullable Loaded<T> loaded;
		final long since;
		boolean accepted;
		long acceptedAt;
		/** Lookups sent when the Store accepted it: only an answer to a later one may end it. */
		int acceptedAfter;
		/** Released ({@link CapeChoices#released}): the next answer to a later lookup ends it, whatever it says. */
		boolean released;

		Choice(long serial, @Nullable String sha256, @Nullable Loaded<T> loaded, long since) {
			this.serial = serial;
			this.none = sha256 == null;
			this.sha256 = sha256;
			this.loaded = loaded;
			this.since = since;
		}

		/** Whether the Store's answer ({@code cape}) is this pick. */
		boolean agrees(@Nullable Asset cape) {
			return none ? cape == null : cape != null && cape.sha256().equals(sha256);
		}
	}

	private static final int LOADING = 0;
	private static final int READY = 1;
	private static final int UPLOADED = 2;
	private static final int FAILED = 3;

	/** An animation's frames: not asked for yet, waiting for room, loading, loaded, playing, failed. */
	private static final int FRAMES_NONE = 0;
	private static final int FRAMES_WAITING = 1;
	private static final int FRAMES_LOADING = 2;
	private static final int FRAMES_READY = 3;
	private static final int FRAMES_PLAYING = 4;
	private static final int FRAMES_FAILED = 5;

	private static final class Loaded<T> {
		final Asset asset;
		/** The poster's hash, with the animation's key for an animated cape (so a static cape of the same poster is apart). */
		final String key;
		final @Nullable CapeAnimation animation;
		/** Pixels per unit the frames are kept and drawn at. */
		final int keptScale;
		int state;
		CapePng.@Nullable Image image;
		/** {@link #image} as {@link Textures#prepareStill} made it on the loader thread, or null (then uploaded from the image). */
		int @Nullable [] prepared;
		/** {@link #wings} of {@link #image}, read on the loader thread; null: read at the upload. */
		@Nullable Boolean imageWings;
		@Nullable T texture;
		/** Whether {@link #texture} draws anything where an elytra takes its texture from (see {@link #hasWings}). */
		boolean wings;
		/** HD art, magnified smoothly ({@link CapeSampling}); its frames too. Known once {@link #samplingKnown}. */
		boolean smooth;
		/** {@link #smooth} was decided (by the loader for a download, at the upload for a pick's picture). */
		boolean samplingKnown;
		long retryAt;
		long retry = ASSET_RETRY_NANOS;
		long lastUsed;
		boolean warned;
		/** Made from your pick's picture ({@link CapeChoices}): never downloaded (its asset has no address of the Store's). */
		boolean local;
		/** Worn by you at some point: its frames are dropped last, and may take room from other players' ({@link #makeRoom}). */
		boolean mine;
		// ---------- an animated cape's frames ----------
		int frames = FRAMES_NONE;
		int @Nullable [][] pixels;
		/** The frame the texture shows (-1: unknown). */
		int shown = -1;
		/** Each frame on the GPU once it was first shown ({@link Textures#uploadFrame}); null: not made (yet). */
		@Nullable Object @Nullable [] frameTextures;
		/** The engine can't keep frames on the GPU ({@link Textures#uploadFrame} answered null): frames are written. */
		boolean frameTexturesOff;
		/** Frames in {@link #frameTextures} (each on the GPU). */
		int framesOnGpu;
		/**
		 * Every frame is on the GPU ({@link #frameTextures}, all of them, every strip in): their heap copies were dropped
		 * ({@link #pixels} is then all nulls), halving what the animation takes. A frame change only copies on the GPU.
		 */
		boolean cpuReleased;
		/**
		 * A frame on the GPU only couldn't be shown, and its frames were decoded again ({@link #redecode}): kept on the heap from
		 * then on, so writing them stays possible.
		 */
		boolean keepCpu;
		/** Set to cancel the strips being loaded; also tells their result apart from an earlier load's. */
		@Nullable AtomicBoolean loading;
		/** Every strip is in ({@link #pixels} has every frame); while not, a frame not in yet holds the latest one that is. */
		boolean complete;
		/** When its strips were asked for (the wall clock), for the log's "first frame / every frame after" line. */
		long framesAskedAt;
		long framesRetryAt;
		long framesRetry = ASSET_RETRY_NANOS;
		boolean framesWarned;
		/** When it was last handed out for drawing (the wall clock of the last {@link #animate}); any thread writes it. */
		volatile long drawnAt = Long.MIN_VALUE / 4;
		@Nullable Shown<T> shownAs;

		Loaded(Asset asset, boolean full, long maxCapeFrameBytes) {
			this.asset = asset;
			this.animation = played(asset, full);
			this.key = key(asset, full);
			this.keptScale = animation == null ? 0 : CapeFrames.keptScale(animation, maxCapeFrameBytes);
		}

		long texels() {
			long texels = (long) asset.width() * asset.height();
			// A still HD cape of 8 to 16 px per unit may be uploaded doubled (CapeSampling.doubles): counted at that size.
			int scale = asset.width() / 64;
			return asset.animation() == null && CapeMagnification.AS_SAMPLED && scale >= 8 && scale <= 16 ? texels * 4 : texels;
		}

		/** Whether its frames are asked for (loading, loaded or playing). */
		boolean holdsFrames() {
			return animation != null && frames >= FRAMES_LOADING && frames <= FRAMES_PLAYING;
		}

		/**
		 * What its frames take on the Java heap (or will once loaded) while they are asked for: nothing once every frame is on the
		 * GPU and their heap copies are dropped ({@link #cpuReleased}).
		 */
		long frameBytes() {
			return holdsFrames() && !cpuReleased ? CapeFrames.bytes(animation.frameCount(), keptScale) : 0;
		}

		/**
		 * What its frames take (or may) on the GPU while they are asked for: each frame gets a texture of its own at its first
		 * showing ({@link Textures#uploadFrame}), unless the engine can't (then nothing: frames are written from the heap).
		 */
		long gpuFrameBytes() {
			return holdsFrames() && !frameTexturesOff && !WRITE_FRAMES ? CapeFrames.bytes(animation.frameCount(), keptScale) : 0;
		}

		int frameWidth() {
			return CapeAnimation.ATLAS_WIDTH * keptScale;
		}

		int frameHeight() {
			return CapeAnimation.ATLAS_HEIGHT * keptScale;
		}
	}

	/** What a player's cape is drawn with: the texture, and the animated cape it plays (null: a static cape). */
	private record Shown<T>(T texture, @Nullable Loaded<T> animated, boolean wings) {
	}

	/** {@code serial}: the lookup's number ({@link #requests} once it was sent). */
	private record Answer(List<UUID> asked, Lookup lookup, int serial) {
	}

	private record Result(String key, CapePng.@Nullable Image image, boolean refused, String reason, boolean smooth, int @Nullable [] prepared,
			@Nullable Boolean wings) {
		Result(String key, CapePng.@Nullable Image image, boolean refused, String reason) {
			this(key, image, refused, reason, false, null, null);
		}
	}

	/**
	 * A strip's frames ({@code frames}, from frame {@code first}), or the failure ({@code frames} null). Posted strip by strip
	 * (owner round 13: a cape moves once its first strip is in, not after its last); {@code last}: every strip is in.
	 */
	private record FramesResult(String key, AtomicBoolean token, int first, int @Nullable [][] frames, boolean last, boolean refused, String reason) {
	}

	/** A download or file that must not be used (its hash or size isn't the Store's). */
	private static final class Mismatch extends Exception {
		Mismatch(String reason) {
			super(reason, null, false, false);
		}
	}

	private final StoreCosmeticsClient client;
	private final @Nullable AssetCache cache;
	private final Textures<T> textures;
	private final Executor loader;
	private final long maxFrameBytes;
	private final long maxCapeFrameBytes;
	// ---------- game thread ----------
	private final Map<UUID, Entry<T>> entries = new HashMap<>();
	private final Map<String, Loaded<T>> assets = new HashMap<>();
	private final ArrayDeque<Loaded<T>> ready = new ArrayDeque<>();
	private final ArrayDeque<Loaded<T>> readyFrames = new ArrayDeque<>();
	private final List<Loaded<T>> playing = new ArrayList<>();
	private final List<UUID> order = new ArrayList<>();
	private boolean enabled;
	private boolean inFlight;
	private long backoffUntil = NEVER;
	private long nextRequestAt = NEVER;
	private long retry = RETRY_NANOS;
	private long now;
	private int mark;
	private int requests;
	/** The number of the lookup whose answer the listener is being told of ({@link #answering}). */
	private int answering;
	private boolean failing;
	private boolean answeredOnce;
	private boolean visibleDirty;
	private boolean prunedCache;
	private long frameWrites;
	private long frameWriteNanos;
	private long frameWriteMax;
	/**
	 * QA ({@code -Dflint.qa.writeFrames=true}): every frame change writes the frame into the one texture, as before frame
	 * textures (for a before/after measure in the same build).
	 */
	private static final boolean WRITE_FRAMES = Boolean.getBoolean("flint.qa.writeFrames");
	/**
	 * QA ({@code -Dflint.qa.keepCpuFrames=true}): frames on the GPU keep their heap copies too, as before they were freed (for
	 * a before/after heap measure in the same build).
	 */
	private static final boolean KEEP_CPU_FRAMES = Boolean.getBoolean("flint.qa.keepCpuFrames");
	/** Frame changes that only copied a frame already on the GPU ({@link Textures#show}), and what they took. */
	private long frameSwitches;
	private long frameSwitchNanos;
	private long frameSwitchMax;
	private @Nullable UUID refreshSoon;
	/** A lookup asked past any cache (your own, after a change) is out: its answer is taken as soon as it is in. */
	private boolean freshInFlight;
	// ---------- from the request and loader threads ----------
	private final ConcurrentLinkedQueue<Answer> answers = new ConcurrentLinkedQueue<>();
	private final ConcurrentLinkedQueue<Result> results = new ConcurrentLinkedQueue<>();
	private final ConcurrentLinkedQueue<FramesResult> frameResults = new ConcurrentLinkedQueue<>();
	// ---------- read from any thread ----------
	private volatile Map<UUID, Shown<T>> visible = Map.of();
	/** The wall clock {@link #animate} last ran at: what {@link #texture} marks an animation drawn with. */
	private volatile long frameMillis;

	/**
	 * {@code cache}: where verified files are kept between launches ({@link AssetCache#forGame} in the game; null: none);
	 * {@code loader}: where assets are read, downloaded and decoded ({@link #loaderThread()} in the game).
	 */
	public StoreCapes(StoreCosmeticsClient client, @Nullable AssetCache cache, Textures<T> textures, Executor loader) {
		this(client, cache, textures, loader, MAX_FRAME_BYTES, MAX_CAPE_FRAME_BYTES);
	}

	/** With a cache in {@code cacheDir} (null: none), in {@link AssetCache}'s layout (tests). */
	StoreCapes(StoreCosmeticsClient client, @Nullable Path cacheDir, Textures<T> textures, Executor loader) {
		this(client, cacheDir == null ? null : new AssetCache(cacheDir), textures, loader, MAX_FRAME_BYTES, MAX_CAPE_FRAME_BYTES);
	}

	/** With other frame budgets: all animations together, and one (tests). */
	StoreCapes(StoreCosmeticsClient client, @Nullable Path cacheDir, Textures<T> textures, Executor loader, long maxFrameBytes,
		long maxCapeFrameBytes) {
		this(client, cacheDir == null ? null : new AssetCache(cacheDir), textures, loader, maxFrameBytes, maxCapeFrameBytes);
	}

	private StoreCapes(StoreCosmeticsClient client, @Nullable AssetCache cache, Textures<T> textures, Executor loader, long maxFrameBytes,
		long maxCapeFrameBytes) {
		this.client = client;
		this.cache = cache;
		this.textures = textures;
		this.loader = loader;
		this.maxFrameBytes = maxFrameBytes;
		this.maxCapeFrameBytes = maxCapeFrameBytes;
	}

	/** One low-priority daemon thread for asset loading. */
	public static Executor loaderThread() {
		return Executors.newSingleThreadExecutor(r -> {
			Thread thread = new Thread(r, "Flint Store capes");
			thread.setDaemon(true);
			thread.setPriority(com.flintclient.client.perf.ThreadPriority.BACKGROUND);
			return thread;
		});
	}

	public StoreCosmeticsClient client() {
		return client;
	}

	/**
	 * Flint's shared cache of verified cosmetic files this game uses (null: none): anything else that loads Store files (the
	 * Cosmetics window, 3D cosmetics) reads and keeps them there, by SHA-256, so nothing is downloaded twice.
	 */
	public @Nullable AssetCache cache() {
		return cache;
	}

	/** Told of every lookup the Store answered, on the game's thread: the 3D cosmetics read their slots from the same answer. */
	public interface Answers {
		void answered(List<UUID> asked, Lookup lookup);
	}

	private @Nullable Answers answersListener;

	/** How many lookups were sent so far (an answer numbered above it was asked after now). Game thread. */
	public int lookups() {
		return requests;
	}

	/** While {@link Answers#answered} runs: the number of the lookup it answers. Game thread. */
	public int answering() {
		return answering;
	}

	/** {@code listener} hears every answered lookup from now on (null: nobody). Game thread. */
	public void listen(@Nullable Answers listener) {
		answersListener = listener;
	}

	/** The game's own, once the engine's side made it: the Cosmetics window plays animated capes through its disk cache. */
	private static volatile @Nullable StoreCapes<?> shared;

	public static @Nullable StoreCapes<?> shared() {
		return shared;
	}

	/** Called by the engine's side with the service it made. */
	public static void share(StoreCapes<?> service) {
		shared = service;
	}

	/**
	 * Any Store file by its SHA-256 (a 3D cosmetic's geometry, texture or animation): the shared cache's copy, else downloaded
	 * from Flint's CDN ({@code cdn}, when given and allowed) and, when that fails, from {@code url}, checked and kept in the
	 * cache. At most {@code maxBytes}. Blocking: a worker thread.
	 */
	public byte[] file(java.net.@Nullable URI cdn, java.net.URI url, String sha256, int maxBytes, String what) throws Exception {
		byte[] bytes = fetch(sha256, maxBytes, () -> client.download(cdn, url, maxBytes, sha256), what);
		store(sha256, bytes);
		return bytes;
	}

	/**
	 * Strip {@code s}'s bytes, checked against its SHA-256: the disk cache's copy, else downloaded from where the endpoint
	 * allows and kept there (so the cape worn and its tile in the Cosmetics window load it once). Blocking: a worker thread.
	 */
	public byte[] strip(CapeAnimation.Strip s) throws Exception {
		byte[] bytes = fetch(s.sha256(), CapeAnimation.MAX_STRIP_BYTES, () -> client.download(s), "strip");
		store(s.sha256(), bytes);
		return bytes;
	}

	/**
	 * Strip {@code s}'s pixels from its {@code bytes}, {@code width} x {@code height}: its lossless WebP copy decoded, or, when
	 * that copy won't decode, its PNG twin (downloaded and cached like any strip); a PNG strip as always. Blocking: a worker
	 * thread.
	 */
	public CapePng.Image stripImage(CapeAnimation.Strip s, byte[] bytes, int width, int height) throws Exception {
		try {
			return CapeAnimation.decode(s, bytes, width, height);
		} catch (CapePng.Refused e) {
			CapeAnimation.Strip png = s.png();
			if (png == null) {
				throw e;
			}
			FlintLog.LOGGER.warn("Flint Store capes: a WebP strip ({}) didn't decode ({}); playing its PNG", s.sha256(), e.getMessage());
			return CapeAnimation.decode(png, strip(png), width, height);
		}
	}

	/**
	 * The texture of the cape {@code player} wears now, or null (none, not loaded yet, or Store capes are off). Any thread. It is
	 * taken to be drawn: an animated cape is advanced by {@link #animate} for a second after.
	 */
	public @Nullable T texture(UUID player) {
		return texture(player, true);
	}

	/** {@link #texture(UUID)}; {@code drawn} false: the caller knows the cape isn't on screen (it isn't advanced for this ask). */
	public @Nullable T texture(UUID player, boolean drawn) {
		Shown<T> shown = visible.get(as(player));
		if (shown == null) {
			return null;
		}
		Loaded<T> animated = shown.animated();
		if (animated != null && drawn) {
			animated.drawnAt = frameMillis;
		}
		return shown.texture();
	}

	/** Whether {@code player} is shown with a Store cape now (without counting as drawn). Any thread. */
	public boolean wears(UUID player) {
		return visible.containsKey(as(player));
	}

	/**
	 * Players drawn under another UUID than the account their cosmetics are looked up for: on an offline-mode server, the
	 * UUID the server gave a player, to their account ({@link OfflineIdentities}). Replaced whole by the game's thread.
	 */
	private volatile Map<UUID, UUID> aliases = Map.of();

	/** Sets {@link #aliases} (the player in the world to their account). Game thread. */
	public void alias(Map<UUID, UUID> worldToAccount) {
		if (!worldToAccount.equals(aliases)) {
			aliases = Map.copyOf(worldToAccount);
		}
	}

	/** The account {@code player} (a UUID in the world) is looked up as. Any thread. */
	public UUID as(UUID player) {
		Map<UUID, UUID> a = aliases;
		if (a.isEmpty()) {
			return player;
		}
		UUID account = a.get(player);
		return account == null ? player : account;
	}

	/**
	 * Whether the cape {@code player} wears now has elytra art (see {@link #hasWings}): an elytra takes its texture from the cape,
	 * as Minecraft's does, only then. Any thread.
	 */
	public boolean wings(UUID player) {
		Shown<T> shown = visible.get(as(player));
		return shown != null && shown.wings();
	}

	/**
	 * Whether a cape texture ({@code argb}, row by row, 64×32 per unit) draws anything in the elytra's part of the layout (x 22–45,
	 * y 0–21 at 1 px per unit), where Minecraft's elytra takes its texture from the wearer's cape. The Store's animated capes have
	 * none (their posters are transparent there), nor do capes drawn without wings: an elytra must then keep the texture Minecraft
	 * would give it, rather than wear an empty one and disappear.
	 */
	static boolean hasWings(int width, int height, int[] argb) {
		int s = width / 64;
		if (s < 1 || width != 64 * s || height != 32 * s || argb.length < width * height) {
			return false;
		}
		for (int y = 0; y < 22 * s; y++) {
			for (int x = 22 * s, row = y * width; x < 46 * s; x++) {
				if ((argb[row + x] >>> 24) != 0) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Once a frame, on the render thread, where the engine allows texture writes (between frames): brings every animated cape
	 * drawn in the last {@link #DRAWN_MILLIS} to the frame of {@code epochMillis} ({@link System#currentTimeMillis}). A texture
	 * is written only when its frame changed. Allocation-free.
	 */
	public void animate(long epochMillis) {
		frameMillis = epochMillis;
		for (int i = 0; i < playing.size(); i++) {
			Loaded<T> l = playing.get(i);
			if (epochMillis - l.drawnAt <= DRAWN_MILLIS && play(l, epochMillis)) {
				// It stopped (a write failed): the list changed under the index.
				i--;
			}
		}
	}

	/**
	 * Brings the animated cape {@code player} wears, if any, to the frame of {@code epochMillis}, now: for an engine that may
	 * write textures while drawing (Minecraft 1.8.9), just before the cape is drawn. Render thread.
	 */
	public void animate(UUID player, long epochMillis) {
		Shown<T> shown = visible.get(as(player));
		Loaded<T> l = shown == null ? null : shown.animated();
		if (l != null && l.frames == FRAMES_PLAYING) {
			frameMillis = epochMillis;
			l.drawnAt = epochMillis;
			play(l, epochMillis);
		}
	}

	/** Writes {@code l}'s frame for {@code epochMillis} if its texture shows another; true when that failed and it stopped. */
	private boolean play(Loaded<T> l, long epochMillis) {
		int[][] pixels = l.pixels;
		T texture = l.texture;
		if (pixels == null || texture == null) {
			return false;
		}
		int f = l.complete ? l.animation.frameAt(epochMillis) : held(pixels, l.animation.frameAt(epochMillis));
		if (f == l.shown || f < 0) {
			return false;
		}
		try {
			long start = System.nanoTime();
			// Each frame is uploaded to the GPU once, the first time it is shown; every change after that copies it into the cape's
			// texture on the GPU (nothing uploaded from the render thread). An engine or GPU without that writes the frame.
			Object[] made = l.frameTextures;
			if (made == null && !l.frameTexturesOff && !WRITE_FRAMES) {
				made = new Object[pixels.length];
				l.frameTextures = made;
			}
			@SuppressWarnings("unchecked")
			T frame = made == null ? null : (T) made[f];
			boolean switched = frame != null;
			if (frame == null && pixels[f] == null) {
				// On the GPU only, yet not there (never expected): its frames are decoded again, from their files.
				redecode(l, "lack frame " + f);
				return true;
			}
			if (frame == null && made != null) {
				frame = textures.uploadFrame("store-capes/" + l.key + "-f" + f, pixels[f], l.frameWidth(), l.frameHeight(), texture);
				if (frame == null) {
					// Written from now on: any frame made on the GPU already goes.
					l.frameTexturesOff = true;
					l.frameTextures = null;
					l.framesOnGpu = 0;
					for (Object o : made) {
						if (o != null) {
							@SuppressWarnings("unchecked")
							T t = (T) o;
							textures.release(t);
						}
					}
				} else {
					made[f] = frame;
					l.framesOnGpu++;
				}
			}
			if (frame == null) {
				textures.write(texture, pixels[f], l.frameWidth(), l.frameHeight());
			} else {
				textures.show(frame, texture, l.frameWidth(), l.frameHeight());
			}
			long took = System.nanoTime() - start;
			frameWriteNanos += took;
			frameWriteMax = Math.max(frameWriteMax, took);
			if (switched) {
				frameSwitches++;
				frameSwitchNanos += took;
				frameSwitchMax = Math.max(frameSwitchMax, took);
			}
			l.shown = f;
			frameWrites++;
			if (made != null && l.framesOnGpu == made.length && l.complete && !l.cpuReleased && !l.keepCpu && l.frameTextures == made
				&& !KEEP_CPU_FRAMES) {
				releaseCpu(l);
			}
			if (frameWrites % 240 == 0) {
				// What an animated cape's frame costs the render thread: its first showing uploads it, every change after that
				// copies it on the GPU.
				FlintLog.LOGGER.info("Flint Store capes: {} frame changes of {}x{}, {} µs on average, {} µs at most; {} copied on the GPU,"
					+ " {} µs on average, {} µs at most", frameWrites, l.frameWidth(), l.frameHeight(), frameWriteNanos / 1000 / frameWrites,
					frameWriteMax / 1000, frameSwitches, frameSwitches == 0 ? 0 : frameSwitchNanos / 1000 / frameSwitches, frameSwitchMax / 1000);
			}
			return false;
		} catch (RuntimeException e) {
			if (l.cpuReleased) {
				// Its frames were on the GPU only: decoded again from their files (and kept on the heap this time), not stopped.
				redecode(l, "couldn't be drawn: " + e);
			} else {
				framesFailed(l, now, true, "couldn't be drawn: " + e);
			}
			return true;
		}
	}

	/**
	 * Every frame of {@code l} is on the GPU, uploaded once and only copied since ({@link Textures#show}): their heap copies go,
	 * halving what the animation takes (Crimson Bloom: ~90 MiB of the heap). Only then: until every frame is up, any of them
	 * may still have to be written from the heap (an upload that fails turns frame textures off for the cape). A new array
	 * replaces {@link Loaded#pixels}, so a preview being made from the old one ({@link #startSharp}) still has it.
	 */
	private void releaseCpu(Loaded<T> l) {
		long freed = l.frameBytes();
		l.pixels = new int[l.animation.frameCount()][];
		l.cpuReleased = true;
		FlintLog.LOGGER.info("Flint Store capes: {} has all {} frames on the GPU; their {} KiB on the heap are freed", l.asset,
			l.animation.frameCount(), freed / 1024);
	}

	/**
	 * {@code l}'s frames were on the GPU only ({@link Loaded#cpuReleased}) and one can't be shown: they are decoded again from
	 * their files (the disk cache, else downloaded and checked) and kept on the heap from now on ({@link Loaded#keepCpu}). The
	 * texture keeps the frame it shows meanwhile; the cape plays again once the first strip is in.
	 */
	private void redecode(Loaded<T> l, String reason) {
		FlintLog.LOGGER.warn("Flint Store capes: {}'s frames on the GPU {}; decoding them again", l.asset, reason);
		stopFrames(l);
		l.keepCpu = true;
		visibleDirty = true;
		startFrames(l, now);
	}

	/**
	 * Frame {@code f} if it is in, else the latest one before it in loop order (wrapping) while the strips stream in; -1: none.
	 * Allocation-free.
	 */
	static int held(int[][] pixels, int f) {
		int n = pixels.length;
		for (int k = 0; k < n; k++) {
			int g = Math.floorMod(f - k, n);
			if (pixels[g] != null) {
				return g;
			}
		}
		return -1;
	}

	/**
	 * Every second or so, on the game's thread: {@code now} from {@link System#nanoTime}; {@code on} whether Store capes are
	 * shown at all (off: nothing is asked, every texture is released); {@code players} who may be drawn, most important first
	 * (you, then the nearest).
	 */
	public void update(long now, boolean on, List<UUID> players) {
		update(now, on, players, players.isEmpty() ? null : players.get(0));
	}

	/**
	 * {@link #update(long, boolean, List)} with {@code self}, the player this game is (null: not known): your animated cape plays
	 * its full strips, everyone else's the Store's smaller preview when it has one.
	 */
	public void update(long now, boolean on, List<UUID> players, @Nullable UUID self) {
		update(now, on, true, players, self);
	}

	/**
	 * {@link #update(long, boolean, List, UUID)}; {@code others} false ("Other players' cosmetics" off): only the players listed
	 * (the caller lists just you) keep a cape, everyone else's goes now, not when they would be forgotten, and their textures are
	 * released as unused.
	 */
	public void update(long now, boolean on, boolean others, List<UUID> players, @Nullable UUID self) {
		this.now = now;
		take(now);
		if (!others && on) {
			Iterator<Map.Entry<UUID, Entry<T>>> it = entries.entrySet().iterator();
			while (it.hasNext()) {
				Map.Entry<UUID, Entry<T>> me = it.next();
				if (!players.contains(me.getKey())) {
					visibleDirty |= me.getValue().cape != null;
					it.remove();
				}
			}
		}
		if (!on) {
			if (enabled) {
				clear();
			}
			enabled = false;
			// Picks made meanwhile are dropped (only Minecraft's capes are drawn), never kept for later.
			takeChoices(now);
			return;
		}
		enabled = true;
		takeChoices(now);
		order.clear();
		mark++;
		for (UUID id : players) {
			if (!askable(id) || order.size() == MAX_PLAYERS) {
				continue;
			}
			Entry<T> e = entries.get(id);
			if (e == null) {
				e = new Entry<>();
				e.firstSeen = now;
				entries.put(id, e);
			} else if (e.mark == mark) {
				continue;
			}
			e.mark = mark;
			e.lastWanted = now;
			order.add(id);
		}
		prune(now);
		for (Map.Entry<UUID, Entry<T>> me : entries.entrySet()) {
			boolean you = me.getKey().equals(self);
			if (me.getValue().self != you) {
				me.getValue().self = you;
				visibleDirty = true;
			}
		}
		expireChoices(now);
		request(now);
		for (UUID id : order) {
			Entry<T> e = entries.get(id);
			if (e.cape != null) {
				boolean full = full(e);
				if (full != e.full) {
					e.full = full;
					visibleDirty = true;
				}
				want(e.cape, full, now);
			}
			// What they are drawn with (and your pick) stays loaded while the cape they change to loads.
			if (e.showing != null) {
				e.showing.lastUsed = now;
			}
			if (e.choice != null && e.choice.loaded != null) {
				e.choice.loaded.lastUsed = now;
			}
		}
		// Frames once every cape worn in view is marked used: only the others may make room.
		for (UUID id : order) {
			Entry<T> e = entries.get(id);
			Asset cape = e.cape;
			Loaded<T> l = cape == null || cape.animation() == null ? null : assets.get(key(cape, e.full));
			if (l != null) {
				wantFrames(l, now, e.self);
			}
		}
		release(now);
		if (visibleDirty) {
			publish();
		}
	}

	/**
	 * Every game tick: takes your picks from the Cosmetics window ({@link CapeChoices}), then uploads at most {@code budget}
	 * textures (and animations) that finished loading, a pick's first. Game thread.
	 */
	public void upload(int budget) {
		if ((sharp != null || sharpShown != null) && System.nanoTime() - sharpAskedAt > PREVIEW_IDLE_NANOS) {
			// The Cosmetics window's preview isn't drawn any more: its frames and texture go.
			dropSharp();
		}
		steadyIdle(false);
		takeChoices(now);
		// What the loader finished is taken every tick (not only at the next update): a cape, and an animation's frames, show
		// the tick they are ready.
		takeLoaded(now);
		int done = 0;
		for (; done < budget && !ready.isEmpty(); done++) {
			Loaded<T> l = ready.poll();
			CapePng.Image image = l.image;
			int[] prepared = l.prepared;
			Boolean imageWings = l.imageWings;
			l.image = null;
			l.prepared = null;
			l.imageWings = null;
			if (l.state != READY || image == null || assets.get(l.key) != l) {
				continue;
			}
			try {
				if (!l.samplingKnown) {
					// A pick's picture (decoded elsewhere): decided here, once.
					l.smooth = CapeSampling.smooth(image.argb(), image.width(), image.height());
					l.samplingKnown = true;
					prepared = null;
					imageWings = null;
					if (l.smooth) {
						image = new CapePng.Image(image.width(), image.height(), CapeSampling.bleed(image.argb(), image.width(), image.height(), 0xFF000000));
					}
				}
				if (prepared == null && CapeSampling.doubles(image.width(), image.height(), l.smooth, l.animation != null)) {
					// A pick's still HD picture, doubled as the loader doubles a download's (CapeSampling.doubles).
					image = new CapePng.Image(image.width() * 2, image.height() * 2, CapeSampling.doubled(image.argb(), image.width(), image.height()));
				}
				l.texture = prepared != null ? textures.uploadPrepared("store-capes/" + l.key, image.width(), image.height(), prepared, l.smooth)
					: textures.upload("store-capes/" + l.key, image.width(), image.height(), image.argb(), l.smooth);
				l.wings = imageWings != null ? imageWings : hasWings(image.width(), image.height(), image.argb());
				l.state = UPLOADED;
				visibleDirty = true;
				// An animated cape's frames are asked for the moment its poster is up.
				wantFrames(l, now);
			} catch (RuntimeException e) {
				fail(l, now, true, "couldn't be uploaded: " + e);
			}
		}
		List<T> retired = null;
		for (; done < budget && !readyFrames.isEmpty(); done++) {
			Loaded<T> l = readyFrames.poll();
			if (l.frames != FRAMES_READY || assets.get(l.key) != l) {
				continue;
			}
			T poster = attach(l);
			if (poster != null) {
				if (retired == null) {
					retired = new ArrayList<>();
				}
				retired.add(poster);
			}
		}
		if (visibleDirty || retired != null) {
			publish();
		}
		if (retired != null) {
			// Nobody is handed a texture after it is gone: the snapshot goes first.
			retired.forEach(textures::release);
		}
	}

	/**
	 * Asks about {@code player} again at once, past any cache (at most every {@link #SIGNAL_NANOS}): the launcher said something
	 * was equipped or removed. Changes nothing by itself: the Store's answer decides.
	 */
	public void refresh(UUID player) {
		refreshSoon = player;
	}

	/**
	 * Whether a {@link #refresh} (or an accepted pick) waits for its lookup, or that lookup is out: the game then updates every
	 * tick instead of once a second, so the answer shows the moment it is in.
	 */
	public boolean refreshing() {
		return refreshSoon != null || freshInFlight;
	}

	/** Forgets everything and releases every texture (Store capes off, or another Store). Game thread. */
	public void clear() {
		dropSharp();
		steadyIdle(true);
		Map<UUID, Shown<T>> none = Map.of();
		visible = none;
		visibleDirty = false;
		for (Loaded<T> l : assets.values()) {
			stopFrames(l);
			if (l.texture != null) {
				textures.release(l.texture);
				l.texture = null;
			}
		}
		assets.clear();
		ready.clear();
		readyFrames.clear();
		playing.clear();
		entries.clear();
		refreshSoon = null;
	}

	/** One line for the log or a dev tour: players known, capes shown, textures, animations, requests, and whether the Store answers. */
	public String describe() {
		int wearing = 0;
		for (Entry<T> e : entries.values()) {
			if (e.cape != null) {
				wearing++;
			}
		}
		int uploaded = 0;
		int animated = 0;
		for (Loaded<T> l : assets.values()) {
			if (l.state == UPLOADED) {
				uploaded++;
			}
			if (l.animation != null) {
				animated++;
			}
		}
		AssetCache.Stats files = cache == null ? null : cache.stats();
		return "Store capes: " + client.endpoint().host() + ", " + entries.size() + " players known, " + wearing + " wearing, "
			+ visible.size() + " shown, " + uploaded + " textures, " + animated + " animated (" + playing.size() + " playing, "
			+ frameBytes() / (1024 * 1024) + " MiB of frames, " + frameWrites + " frame writes"
			+ (frameWrites == 0 ? "" : String.format(java.util.Locale.ROOT, " of %.1f µs on average", frameWriteNanos / 1000.0 / frameWrites))
			+ (frameSwitches == 0 ? "" : String.format(java.util.Locale.ROOT, ", %d copied on the GPU at %.1f µs on average, %.1f µs at most",
				frameSwitches, frameSwitchNanos / 1000.0 / frameSwitches, frameSwitchMax / 1000.0))
			+ (framesOnGpu() == 0 ? "" : ", " + framesOnGpu() / (1024 * 1024) + " MiB of frames on the GPU")
			+ "), " + requests + " lookups"
			+ (files == null ? "" : ", " + files.downloads() + " downloads (" + files.downloadedBytes() / 1024 + " KiB), " + files.hits()
				+ " read from the cache (" + files.hitBytes() / 1024 + " KiB)")
			+ (failing ? ", waiting for the Store" : "");
	}

	// ---------- lookups ----------

	private void request(long now) {
		if (inFlight || now - backoffUntil < 0 || now - nextRequestAt < 0) {
			return;
		}
		// First what must be asked (in order: you, then the nearest): newcomers, expired answers, the launcher's signal.
		List<UUID> batch = new ArrayList<>();
		boolean due = false;
		int newcomers = 0;
		for (UUID id : order) {
			Entry<T> e = entries.get(id);
			boolean must;
			if (!e.known) {
				must = true;
				newcomers++;
				due |= now - e.firstSeen >= DEBOUNCE_NANOS;
			} else if (id.equals(refreshSoon) && now - e.fetchedAt >= SIGNAL_NANOS) {
				must = true;
				due = true;
			} else {
				must = now - e.freshUntil >= 0;
				due |= must;
			}
			if (must && batch.size() < StoreCosmeticsClient.MAX_BATCH) {
				batch.add(id);
			}
		}
		// A full request's worth of newcomers needn't wait for more.
		due |= newcomers >= StoreCosmeticsClient.MAX_BATCH;
		if (!due || batch.isEmpty()) {
			return;
		}
		// Then, with room left, the answers that would be due within AHEAD_NANOS go along, and those at least PIGGYBACK_NANOS
		// old (nearest first): the request goes anyway, so a cape changed near you shows sooner for no request more.
		for (UUID id : order) {
			if (batch.size() == StoreCosmeticsClient.MAX_BATCH) {
				break;
			}
			Entry<T> e = entries.get(id);
			boolean soon = now - e.freshUntil < 0 && now - e.freshUntil >= -AHEAD_NANOS;
			if (e.known && (soon || now - e.fetchedAt >= PIGGYBACK_NANOS) && !batch.contains(id)) {
				batch.add(id);
			}
		}
		boolean fresh = refreshSoon != null && batch.contains(refreshSoon);
		if (fresh) {
			refreshSoon = null;
		}
		inFlight = true;
		freshInFlight = fresh;
		int serial = ++requests;
		nextRequestAt = now + MIN_INTERVAL_NANOS;
		List<UUID> asked = List.copyOf(batch);
		client.lookup(asked, fresh).whenComplete((lookup, error) -> answers.add(new Answer(asked,
			lookup != null ? lookup : new Lookup(StoreCosmeticsClient.Status.FAILED, Map.of(), -1, -1), serial)));
	}

	/** Picks up lookups and loaded assets that finished since the last update. */
	private void take(long now) {
		Answer a;
		while ((a = answers.poll()) != null) {
			inFlight = false;
			freshInFlight = false;
			Lookup l = a.lookup();
			if (l.status() == StoreCosmeticsClient.Status.OK) {
				long fresh = l.maxAgeSeconds() < 0 ? DEFAULT_FRESH_NANOS
					: Math.max(MIN_FRESH_NANOS, Math.min(MAX_FRESH_NANOS, TimeUnit.SECONDS.toNanos(Math.min(l.maxAgeSeconds(), 86_400))));
				for (UUID id : a.asked()) {
					Entry<T> e = entries.get(id);
					if (e == null) {
						// Forgotten (or Store capes turned off) while the request was out.
						continue;
					}
					Asset cape = l.capes().get(id);
					if (!e.known || !Objects.equals(cape, e.cape)) {
						visibleDirty = true;
					}
					e.cape = cape;
					e.known = true;
					e.fetchedAt = now;
					e.freshUntil = now + fresh;
					Choice<T> c = e.choice;
					if (c != null && c.accepted && a.serial() > c.acceptedAfter && (c.released || c.agrees(cape))) {
						// The Store's public answer is your pick now: it takes over (the same texture, so nothing moves).
						e.choice = null;
						visibleDirty = true;
					}
				}
				retry = RETRY_NANOS;
				if (failing || !answeredOnce) {
					FlintLog.LOGGER.info("Flint Store capes: {} answers ({} of {} players asked wear a cape)", client.endpoint().host(),
						l.capes().size(), a.asked().size());
				}
				failing = false;
				answeredOnce = true;
				Answers listener = answersListener;
				if (listener != null) {
					answering = a.serial();
					listener.answered(a.asked(), l);
				}
			} else {
				long given = l.retryAfterSeconds() > 0 ? Math.min(TimeUnit.SECONDS.toNanos(l.retryAfterSeconds()), MAX_RETRY_AFTER_NANOS) : 0;
				long wait = Math.max(retry, given);
				backoffUntil = now + wait;
				retry = Math.min(retry * 2, MAX_RETRY_NANOS);
				if (!failing) {
					FlintLog.LOGGER.warn("Flint Store capes: {} {}; asking again in {} s (capes already shown stay up to {} min)",
						client.endpoint().host(), switch (l.status()) {
							case OFFLINE -> "can't be reached";
							case BUSY -> "is busy";
							default -> "answered in a way Flint doesn't understand";
						}, TimeUnit.NANOSECONDS.toSeconds(wait), TimeUnit.NANOSECONDS.toMinutes(STALE_NANOS));
				}
				failing = true;
			}
		}
		takeLoaded(now);
	}

	/** Picks up the textures and animations the loader finished. */
	private void takeLoaded(long now) {
		Result r;
		while ((r = results.poll()) != null) {
			Loaded<T> l = assets.get(r.key());
			if (l == null || l.state != LOADING) {
				continue;
			}
			if (r.image() != null) {
				l.image = r.image();
				l.prepared = r.prepared();
				l.imageWings = r.wings();
				l.smooth = r.smooth();
				l.samplingKnown = true;
				l.state = READY;
				l.retry = ASSET_RETRY_NANOS;
				ready.add(l);
			} else {
				fail(l, now, r.refused(), r.reason());
			}
		}
		FramesResult f;
		while ((f = frameResults.poll()) != null) {
			Loaded<T> l = assets.get(f.key());
			if (l == null || l.frames < FRAMES_LOADING || l.frames > FRAMES_PLAYING || l.loading != f.token()) {
				// Released, or loaded again since: the frames are dropped.
				continue;
			}
			int[][] got = f.frames();
			if (got == null) {
				l.loading = null;
				framesFailed(l, now, f.refused(), f.reason());
				continue;
			}
			if (l.pixels == null) {
				l.pixels = new int[l.animation.frameCount()][];
			}
			System.arraycopy(got, 0, l.pixels, f.first(), got.length);
			if (f.last()) {
				l.loading = null;
				l.complete = true;
				l.framesRetry = ASSET_RETRY_NANOS;
				FlintLog.LOGGER.info("Flint Store capes: {} has all {} frames {} ms after they were asked for", l.asset, l.animation.frameCount(),
					System.currentTimeMillis() - l.framesAskedAt);
			}
			if (l.frames == FRAMES_LOADING) {
				// Its first strip: it plays now, the rest fill in as they come (owner round 13).
				l.frames = FRAMES_READY;
				readyFrames.add(l);
				FlintLog.LOGGER.info("Flint Store capes: {} moves {} ms after its strips were asked for (strip 1 of {})", l.asset,
					System.currentTimeMillis() - l.framesAskedAt, l.animation.strips().size());
			}
		}
	}

	/** Forgets players out of view for {@link #FORGET_NANOS}, and drops answers older than {@link #STALE_NANOS}. */
	private void prune(long now) {
		Iterator<Entry<T>> it = entries.values().iterator();
		while (it.hasNext()) {
			Entry<T> e = it.next();
			if (now - e.lastWanted > FORGET_NANOS) {
				visibleDirty |= e.cape != null;
				it.remove();
			} else if (e.known && now - e.fetchedAt > STALE_NANOS) {
				// Too old to trust: no cape until the Store answers again.
				visibleDirty |= e.cape != null;
				e.cape = null;
				e.known = false;
				e.firstSeen = now - DEBOUNCE_NANOS;
			}
		}
	}

	// ---------- assets ----------

	/** The texture an asset is loaded as for you: its poster's hash, and its animation's key for an animated cape. */
	static String key(Asset asset) {
		return key(asset, true);
	}

	/**
	 * The texture an asset is loaded as ({@code full}: for you, else for another player): its poster's hash, and the key of the
	 * animation it plays ({@link #played}) for an animated cape.
	 */
	static String key(Asset asset, boolean full) {
		CapeAnimation animation = played(asset, full);
		return animation == null ? asset.sha256() : asset.sha256() + "." + animation.key();
	}

	/** The animation an asset plays: the full one for you ({@code full}), else its preview when there is one; null: static. */
	static @Nullable CapeAnimation played(Asset asset, boolean full) {
		CapeAnimation animation = asset.animation();
		return animation == null || full ? animation : animation.forOthers();
	}

	/**
	 * Whether {@code e}'s cape plays its full animation: yours always; another player's too, at the quality you see on yourself,
	 * while the frames budget has room for it and still for one cape of yours ({@link CapeFrames#MAX_BYTES}). A choice once
	 * loaded is kept (no switching back and forth as others come and go); past the budget, the Store's smaller preview.
	 */
	private boolean full(Entry<T> e) {
		Asset cape = e.cape;
		CapeAnimation animation = cape == null ? null : cape.animation();
		if (e.self || animation == null || animation.forOthers() == animation) {
			return true;
		}
		Loaded<T> f = assets.get(key(cape, true));
		if (f != null && f.state != FAILED) {
			return true;
		}
		Loaded<T> p = assets.get(key(cape, false));
		if (p != null && p.state != FAILED) {
			return false;
		}
		long need = CapeFrames.bytes(animation.frameCount(), CapeFrames.keptScale(animation, maxCapeFrameBytes));
		return fits(need, Math.min(maxCapeFrameBytes, maxFrameBytes / 2));
	}

	private void want(Asset asset, boolean full, long now) {
		String key = key(asset, full);
		Loaded<T> l = assets.get(key);
		if (l != null && l.local && l.state == FAILED) {
			// A pick's texture that couldn't be uploaded: the Store's own asset (with its address) is loaded instead.
			assets.remove(key);
			l = null;
		}
		if (l == null) {
			if (assets.size() >= MAX_TEXTURES || texels() + (long) asset.width() * asset.height() > MAX_TEXELS) {
				// Over the budget: no Store cape for this one until others are released.
				return;
			}
			l = new Loaded<>(asset, full, maxCapeFrameBytes);
			assets.put(key, l);
			start(l);
		} else if (l.state == FAILED && now - l.retryAt >= 0) {
			start(l);
		}
		l.lastUsed = now;
	}

	private long texels() {
		long total = 0;
		for (Loaded<T> l : assets.values()) {
			if (l.state != FAILED) {
				total += l.texels();
			}
		}
		return total;
	}

	private void start(Loaded<T> l) {
		l.state = LOADING;
		Asset asset = l.asset;
		String key = l.key;
		boolean prune = !prunedCache;
		prunedCache = true;
		try {
			loader.execute(() -> {
				if (prune) {
					pruneCache();
				}
				results.add(load(key, asset));
			});
		} catch (RejectedExecutionException e) {
			fail(l, now, false, "the loader is closed");
		}
	}

	private void fail(Loaded<T> l, long now, boolean refused, String reason) {
		l.state = FAILED;
		l.image = null;
		l.prepared = null;
		l.imageWings = null;
		// A player kept on their previous cape while this one loaded gets no Flint cape now (Minecraft's, as before).
		visibleDirty = true;
		if (refused) {
			l.retryAt = now + ASSET_REFUSED_NANOS;
			if (!l.warned) {
				l.warned = true;
				FlintLog.LOGGER.warn("Flint Store capes: {} refused: {}", l.asset, reason);
			}
		} else {
			l.retryAt = now + l.retry;
			l.retry = Math.min(l.retry * 2, MAX_RETRY_NANOS);
		}
	}

	// ---------- animated capes ----------

	/** Every animated cape's frames on the Java heap, loaded or being loaded. */
	private long frameBytes() {
		long total = 0;
		for (Loaded<T> l : assets.values()) {
			total += l.frameBytes();
		}
		return total;
	}

	/** Every animated cape's frames on the GPU, or that may be once shown ({@link Loaded#gpuFrameBytes}). */
	private long gpuFrameBytes() {
		long total = 0;
		for (Loaded<T> l : assets.values()) {
			total += l.gpuFrameBytes();
		}
		return total;
	}

	/** The frames on the GPU now (each frame texture made, {@link Loaded#framesOnGpu}). */
	long framesOnGpu() {
		long total = 0;
		for (Loaded<T> l : assets.values()) {
			if (l.animation != null) {
				total += CapeFrames.bytes(l.framesOnGpu, l.keptScale);
			}
		}
		return total;
	}

	/**
	 * Whether {@code need} more bytes of an animation's frames fit, {@code spare} kept free: on the heap within the frames
	 * budget, and with their GPU copies within twice that (what the budget allowed before frames on the GPU left the heap:
	 * every frame on the heap and on the GPU). A new animation counts on both, as it does until all its frames are on the GPU;
	 * then only on the GPU, so more animations play at once, never in more memory than before.
	 */
	private boolean fits(long need, long spare) {
		long max = maxFrameBytes - spare;
		long heap = frameBytes();
		return heap + need <= max && heap + gpuFrameBytes() + 2 * need <= 2 * max;
	}

	/** Asks for an animated cape's frames once its poster is up (again after a failure, once its wait is over). */
	private void wantFrames(Loaded<T> l, long now) {
		wantFrames(l, now, l.mine);
	}

	/** {@link #wantFrames(Loaded, long)}; {@code yours}: your own cape, which may take room from other players' in view. */
	private void wantFrames(Loaded<T> l, long now, boolean yours) {
		if (yours) {
			l.mine = true;
		}
		if (l.state != UPLOADED || l.animation == null) {
			return;
		}
		if (l.frames == FRAMES_NONE || l.frames == FRAMES_WAITING || l.frames == FRAMES_FAILED && now - l.framesRetryAt >= 0) {
			startFrames(l, now);
		}
	}

	private void startFrames(Loaded<T> l, long now) {
		CapeAnimation animation = l.animation;
		long need = CapeFrames.bytes(animation.frameCount(), l.keptScale);
		if (!fits(need, 0)) {
			makeRoom(need, now, l.mine);
		}
		if (!fits(need, 0)) {
			if (l.frames != FRAMES_WAITING) {
				FlintLog.LOGGER.info("Flint Store capes: {} keeps its poster until other animations make room ({} MiB of frames shown)",
					l.asset, frameBytes() / (1024 * 1024));
			}
			l.frames = FRAMES_WAITING;
			return;
		}
		AtomicBoolean token = new AtomicBoolean();
		l.loading = token;
		l.frames = FRAMES_LOADING;
		l.complete = false;
		l.pixels = null;
		l.framesAskedAt = System.currentTimeMillis();
		StripsLoad load = new StripsLoad(l.key, animation, l.keptScale, textures.frameLayout(), token,
			animation != l.asset.animation() ? "preview strip" : "strip", l.smooth);
		try {
			loader.execute(load);
		} catch (RejectedExecutionException e) {
			framesFailed(l, now, false, "the loader is closed");
		}
	}

	/**
	 * Releases animated capes nobody in view wears (least recently worn first, other players' before yours) until {@code need}
	 * more bytes of frames fit; for your own cape ({@code yours}), other players' in view give their frames back too (they
	 * keep their poster and play again when there is room).
	 */
	private void makeRoom(long need, long now, boolean yours) {
		List<Loaded<T>> idle = new ArrayList<>();
		for (Loaded<T> l : assets.values()) {
			if (l.holdsFrames() && l.lastUsed != now && l.frames != FRAMES_LOADING) {
				idle.add(l);
			}
		}
		idle.sort(Comparator.comparing((Loaded<T> l) -> l.mine).thenComparingLong(l -> l.lastUsed));
		if (yours) {
			for (Loaded<T> l : assets.values()) {
				if (fits(need, 0)) {
					break;
				}
				if (!l.mine && l.frames == FRAMES_PLAYING) {
					// In view, but another player's: back to its poster (its frames asked for again once there is room).
					stopFrames(l);
					l.frames = FRAMES_WAITING;
					visibleDirty = true;
				}
			}
		}
		List<T> released = new ArrayList<>();
		for (Loaded<T> l : idle) {
			if (fits(need, 0)) {
				break;
			}
			assets.remove(l.key);
			stopFrames(l);
			if (l.texture != null) {
				released.add(l.texture);
				l.texture = null;
			}
			visibleDirty = true;
		}
		if (!released.isEmpty()) {
			publish();
			released.forEach(textures::release);
		}
	}

	/**
	 * Starts playing {@code l}'s loaded frames: in its poster's texture when they are its size, else in a texture of their own
	 * (64×32 at their scale, the cape region showing frame 0). Answers the poster texture it replaced, to release once the
	 * snapshot no longer hands it out.
	 */
	private @Nullable T attach(Loaded<T> l) {
		T poster = l.texture;
		int[][] pixels = l.pixels;
		if (l.state != UPLOADED || poster == null || pixels == null) {
			framesFailed(l, now, false, "its poster isn't up");
			return null;
		}
		T own = null;
		try {
			if (l.keptScale != l.asset.width() / 64) {
				int s = l.keptScale;
				own = textures.upload("store-capes/" + l.key + "-" + s, 64 * s, 32 * s, new int[64 * s * 32 * s], l.smooth);
				// Strip 0 always comes first: frame 0 is in.
				textures.write(own, pixels[0], l.frameWidth(), l.frameHeight());
				l.texture = own;
				// Only the frames are drawn into it: nothing where an elytra looks.
				l.wings = false;
			}
			// The texture shows frame 0 (the poster is frame 0).
			l.shown = 0;
			l.frames = FRAMES_PLAYING;
			playing.add(l);
			visibleDirty = true;
			FlintLog.LOGGER.info("Flint Store capes: {} plays at {} px per unit ({} KiB of frames, {})", l.asset, l.keptScale,
				l.frameBytes() / 1024, own == null ? "in its poster's texture" : "in a texture of its own");
			return own == null ? null : poster;
		} catch (RuntimeException e) {
			if (own != null) {
				l.texture = poster;
				textures.release(own);
			}
			framesFailed(l, now, true, "couldn't be uploaded: " + e);
			return null;
		}
	}

	private void framesFailed(Loaded<T> l, long now, boolean refused, String reason) {
		int[][] pixels = l.pixels;
		Object[] made = l.frameTextures;
		if (l.frames == FRAMES_PLAYING && pixels != null && (pixels[0] != null || made != null && made[0] != null) && l.texture != null
			&& l.shown != 0) {
			// A strip after the first failed while it played: it stands still on frame 0, the poster's picture.
			try {
				if (pixels[0] != null) {
					textures.write(l.texture, pixels[0], l.frameWidth(), l.frameHeight());
				} else {
					@SuppressWarnings("unchecked")
					T first = (T) made[0];
					textures.show(first, l.texture, l.frameWidth(), l.frameHeight());
				}
			} catch (RuntimeException e) {
				// The texture keeps the frame it had.
			}
		}
		stopFrames(l);
		l.frames = FRAMES_FAILED;
		if (refused) {
			l.framesRetryAt = now + ASSET_REFUSED_NANOS;
			if (!l.framesWarned) {
				l.framesWarned = true;
				FlintLog.LOGGER.warn("Flint Store capes: the animation of {} refused (its poster stays): {}", l.asset, reason);
			}
		} else {
			l.framesRetryAt = now + l.framesRetry;
			l.framesRetry = Math.min(l.framesRetry * 2, MAX_RETRY_NANOS);
		}
	}

	/** Drops {@code l}'s frames: a load in progress is cancelled, playing stops (the texture keeps the frame it shows). */
	private void stopFrames(Loaded<T> l) {
		AtomicBoolean loading = l.loading;
		if (loading != null) {
			loading.set(true);
			l.loading = null;
		}
		if (l.frames == FRAMES_PLAYING) {
			playing.remove(l);
		}
		l.pixels = null;
		l.complete = false;
		l.shown = -1;
		Object[] made = l.frameTextures;
		l.frameTextures = null;
		l.frameTexturesOff = false;
		l.framesOnGpu = 0;
		l.cpuReleased = false;
		if (made != null) {
			for (Object o : made) {
				if (o != null) {
					@SuppressWarnings("unchecked")
					T t = (T) o;
					textures.release(t);
				}
			}
		}
		if (l.frames != FRAMES_FAILED) {
			l.frames = FRAMES_NONE;
		}
	}

	/** Releases textures nobody in view has worn for {@link #RELEASE_NANOS}. */
	private void release(long now) {
		List<T> released = null;
		Iterator<Loaded<T>> it = assets.values().iterator();
		while (it.hasNext()) {
			Loaded<T> l = it.next();
			if (l.state != LOADING && now - l.lastUsed > RELEASE_NANOS) {
				stopFrames(l);
				if (l.texture != null) {
					if (released == null) {
						released = new ArrayList<>();
					}
					released.add(l.texture);
					l.texture = null;
				}
				it.remove();
				visibleDirty = true;
			}
		}
		if (released != null) {
			// Nobody is handed a texture after it is gone: the snapshot goes first.
			publish();
			released.forEach(textures::release);
		}
	}

	private void publish() {
		Map<UUID, Shown<T>> shown = new HashMap<>();
		for (Map.Entry<UUID, Entry<T>> me : entries.entrySet()) {
			Entry<T> e = me.getValue();
			Loaded<T> l = drawn(e);
			e.showing = l;
			if (l != null) {
				Shown<T> s = l.shownAs;
				if (s == null || s.texture() != l.texture || s.wings() != l.wings) {
					s = new Shown<>(l.texture, l.animation != null ? l : null, l.wings);
					l.shownAs = s;
				}
				shown.put(me.getKey(), s);
			}
		}
		visible = shown.isEmpty() ? Map.of() : Collections.unmodifiableMap(shown);
		visibleDirty = false;
	}

	/**
	 * What {@code e} is drawn with: your pick while there is one, else the Store's answer, once its texture is up. While that
	 * one loads, what is shown stays (never Minecraft's cape in between); None, or a cape that can't come, is no Flint cape.
	 */
	private @Nullable Loaded<T> drawn(Entry<T> e) {
		Choice<T> c = e.choice;
		boolean none = c != null ? c.none : e.cape == null;
		if (none) {
			return null;
		}
		Loaded<T> target = c != null ? c.loaded : assets.get(key(e.cape, e.full));
		if (up(target)) {
			return target;
		}
		// A pick whose picture isn't here keeps what is shown until the Store's answer replaces it.
		boolean coming = c != null || target != null && target.state != FAILED;
		return coming && up(e.showing) ? e.showing : null;
	}

	/** Loaded, uploaded and not released. */
	private boolean up(@Nullable Loaded<T> l) {
		return l != null && l.texture != null && assets.get(l.key) == l;
	}

	// ---------- your picks in the Cosmetics window ----------

	/** Whether {@code id} may be asked about (and shown with a Store cape): a Mojang account, or anyone on a Store on this computer. */
	private boolean askable(@Nullable UUID id) {
		// A Store on this computer (development, QA's offline identity) may be asked about anyone.
		return id != null && (id.version() == 4 || client.endpoint().loopback());
	}

	/** Takes the Cosmetics window's notes ({@link CapeChoices}). Game thread. */
	private void takeChoices(long now) {
		for (CapeChoices.Note note; (note = CapeChoices.take()) != null;) {
			if (note instanceof CapeChoices.Seen seen) {
				if (cache != null) {
					try {
						loader.execute(() -> store(seen.sha256(), seen.png()));
					} catch (RejectedExecutionException e) {
						// Not kept: the texture is downloaded when it is needed.
					}
				}
			} else if (note instanceof CapeChoices.Chose chose) {
				if (!enabled || !askable(chose.player())) {
					// Store capes are off (only Minecraft's capes), or not for this id.
					continue;
				}
				Entry<T> e = entries.get(chose.player());
				if (e == null) {
					e = new Entry<>();
					e.firstSeen = now;
					e.lastWanted = now;
					entries.put(chose.player(), e);
				}
				String sha = chose.sha256();
				e.choice = new Choice<>(chose.serial(), sha, sha == null ? null : local(sha, chose.image(), chose.animation(), now), now);
				visibleDirty = true;
			} else if (note instanceof CapeChoices.Released released) {
				Entry<T> e = entries.get(released.player());
				Choice<T> c = e == null ? null : e.choice;
				if (c != null && c.serial == released.serial()) {
					c.accepted = true;
					c.released = true;
					c.acceptedAt = now;
					c.acceptedAfter = requests;
					refreshSoon = released.player();
				}
			} else if (note instanceof CapeChoices.Settled settled) {
				Entry<T> e = entries.get(settled.player());
				Choice<T> c = e == null ? null : e.choice;
				if (c == null || c.serial != settled.serial()) {
					// An earlier pick: the one after it is still on its way.
					continue;
				}
				if (settled.accepted()) {
					c.accepted = true;
					c.acceptedAt = now;
					c.acceptedAfter = requests;
					// The Store took it: its public answer is asked for past any cache, and ends the pick once it agrees.
					refreshSoon = settled.player();
				} else {
					// Refused: what the Store last said is shown again (it is still loaded: it was shown before the pick).
					e.choice = null;
					visibleDirty = true;
				}
			}
		}
	}

	/** Picks the Store hasn't settled in {@link #PENDING_HOLD_NANOS}, or whose answer didn't agree in {@link #CONFIRMED_HOLD_NANOS}, go. */
	private void expireChoices(long now) {
		for (Map.Entry<UUID, Entry<T>> me : entries.entrySet()) {
			Choice<T> c = me.getValue().choice;
			if (c == null) {
				continue;
			}
			boolean over = c.accepted ? now - c.acceptedAt > CONFIRMED_HOLD_NANOS : now - c.since > PENDING_HOLD_NANOS;
			if (over) {
				me.getValue().choice = null;
				visibleDirty = true;
				if (c.accepted) {
					// The Store's answer stands now: asked again in case the last one was a cached copy.
					refreshSoon = me.getKey();
				}
			}
		}
	}

	/**
	 * The texture of a pick's picture: the one already loaded for that hash, or one made from {@code image} (uploaded with the
	 * next textures, first in line). Null when there is no picture, or no room for it.
	 */
	private @Nullable Loaded<T> local(String sha256, CapePng.@Nullable Image image, @Nullable CapeAnimation animation, long now) {
		Loaded<T> l = assets.get(animation == null ? sha256 : sha256 + "." + animation.key());
		if (l != null && l.state != FAILED) {
			l.lastUsed = now;
			return l;
		}
		if (image == null || image.width() > StoreCosmeticsClient.MAX_CAPE_WIDTH || image.height() > StoreCosmeticsClient.MAX_CAPE_HEIGHT
			|| image.argb().length < image.width() * image.height()) {
			return l;
		}
		if (l == null) {
			if (assets.size() >= MAX_TEXTURES || texels() + (long) image.width() * image.height() > MAX_TEXELS) {
				return null;
			}
			// An animated cape keeps its manifest: its frames come from the strips (the shared cache has them once the window
			// played its card), so it plays on you as soon as they are cut, not only after the Store's public answer.
			l = new Loaded<>(new Asset("local", 0, LOCAL, sha256, image.width(), image.height(), animation), true, maxCapeFrameBytes);
			l.local = true;
			l.mine = true;
			assets.put(l.key, l);
		}
		if (l.samplingKnown && l.smooth) {
			// Known HD art loaded again from a pick's picture: its edges bled as the loader bleeds a download's.
			image = new CapePng.Image(image.width(), image.height(), CapeSampling.bleed(image.argb(), image.width(), image.height(), 0xFF000000));
		}
		l.image = image;
		// made from this picture at the upload (a download's loader-side preparation is not for it)
		l.prepared = null;
		l.imageWings = null;
		l.state = READY;
		l.lastUsed = now;
		ready.remove(l);
		ready.addFirst(l);
		return l;
	}

	/**
	 * The Cosmetics window's preview player: the texture of the cape whose whole texture is {@code poster} (its PNG hashing to
	 * {@code sha256}, as the Flint app checked it), playing {@code animation} (null: a still cape) exactly as your cape plays in
	 * the world: the same frames, kept and advanced by this same code at the wall clock's frame ({@link CapeAnimation#frameAt}
	 * of {@code epochMillis}). Made from the window's picture (nothing is downloaded for the poster; the frames come from the
	 * strips through the shared cache, checked), uploaded at once, first frame within a tick of its strips being cut. A pick of
	 * the same cape ({@link CapeChoices#choose} with the same animation) then wears this very texture: on you, already playing.
	 * Null while it can't be had (no room: the window draws its own still texture). Advances the frame now (the window draws
	 * between frames' passes, as 1.8.9's cape layer does); allocation-free once up. Game thread.
	 */
	public @Nullable T preview(String sha256, CapePng.Image poster, @Nullable CapeAnimation animation, long epochMillis) {
		return preview(sha256, poster, animation, epochMillis, 0);
	}

	/**
	 * {@link #preview(String, CapePng.Image, CapeAnimation, long)} for a preview player whose cape is shown at {@code unitPixels}
	 * screen pixels per cape unit (0: unknown). Where that is below what the art has, the preview gets a texture of its own
	 * ({@link Sharp}): every frame area-averaged to the size it is shown (on a worker thread, kept), uploaded without mipmaps
	 * and drawn with linear filtering, so the small turning cape is as sharp as the art allows there: the worn texture's
	 * mipmaps (which a cape far away in the world needs, owner round 6) blurred it (owner round 8, shot 185). The worn texture
	 * and how it is sampled are untouched. Until those frames are made (a few hundred milliseconds for an HD animation), the
	 * poster made sharp, else the worn texture, shows. Game thread.
	 */
	public @Nullable T preview(String sha256, CapePng.Image poster, @Nullable CapeAnimation animation, long epochMillis, float unitPixels) {
		Loaded<T> l = local(sha256, poster, animation, now);
		if (l == null) {
			return null;
		}
		if (l.state == READY || !readyFrames.isEmpty() || !results.isEmpty() || !frameResults.isEmpty()) {
			// Its upload (and its frames' attach) now, not at the next tick.
			upload(1);
		}
		T texture = l.texture;
		if (texture == null || assets.get(l.key) != l) {
			return null;
		}
		if (l.animation != null && (l.frames == FRAMES_NONE || l.frames == FRAMES_WAITING)) {
			wantFrames(l, now);
		}
		T own = unitPixels > 0 ? sharp(l, poster, epochMillis, unitPixels) : null;
		if (own != null) {
			return own;
		}
		if (l.animation != null) {
			l.drawnAt = epochMillis;
			if (l.frames == FRAMES_PLAYING) {
				frameMillis = epochMillis;
				play(l, epochMillis);
			}
			texture = l.texture;
		}
		return texture;
	}

	// ---------- the preview player's own texture ----------

	/** QA's before/after: {@code -Dflint.qa.wornCapePreview=true} draws the preview with the worn texture, as before 1.0.5 round 8. */
	private static final boolean WORN_PREVIEW = Boolean.getBoolean("flint.qa.wornCapePreview");
	/** The preview's frames (Java heap) at most: past this they are made at fewer pixels per unit. */
	static final long PREVIEW_BYTES = 64L * 1024 * 1024;
	/** A preview not drawn for this long gives its frames and texture back. */
	static final long PREVIEW_IDLE_NANOS = TimeUnit.SECONDS.toNanos(5);

	/**
	 * The preview player's cape at the size it is shown: made from {@link #loaded}'s frames (or its poster, a still cape or an
	 * animation whose frames aren't here yet) at {@link #scale} pixels per unit, the 22 × 17 units of the cape atlas each, in
	 * {@link Textures#frameLayout}; then its texture ({@link Textures#uploadPreview}, 64 × 32 units), one frame written into it
	 * when the wall clock's frame changes.
	 */
	private static final class Sharp<T> {
		final Loaded<T> loaded;
		final boolean fromFrames;
		final int sourceScale;
		final int scale;
		final AtomicBoolean cancelled = new AtomicBoolean();
		volatile int @Nullable [][] frames;
		volatile boolean failed;
		@Nullable T texture;
		int shown = -1;

		Sharp(Loaded<T> loaded, boolean fromFrames, int sourceScale, int scale) {
			this.loaded = loaded;
			this.fromFrames = fromFrames;
			this.sourceScale = sourceScale;
			this.scale = scale;
		}
	}

	/** The one being made (or shown), and the one whose texture is up (kept while the next is made: no flicker). */
	private @Nullable Sharp<T> sharp;
	private @Nullable Sharp<T> sharpShown;
	private long sharpAskedAt;
	private int sharpSerial;
	/** The engine has no preview textures ({@link Textures#uploadPreview} answered null), or making one failed. */
	private boolean sharpOff;
	private @Nullable Executor sharpWorker;
	private long sharpWriteNanos;
	private long sharpWrites;

	/** The preview's own texture for {@code l} at {@code unitPixels}, or null (the worn texture then shows). Game thread. */
	private @Nullable T sharp(Loaded<T> l, CapePng.Image poster, long epochMillis, float unitPixels) {
		if (sharpOff || WORN_PREVIEW) {
			return null;
		}
		sharpAskedAt = System.nanoTime();
		if (l.animation != null && l.frames == FRAMES_PLAYING && !l.complete) {
			// Its strips are still streaming in (owner round 13: it moves within a second): the worn texture plays them; the
			// preview's own frames are made once every frame is in.
			return null;
		}
		int[][] framesNow = l.pixels;
		boolean fromFrames = l.animation != null && l.frames == FRAMES_PLAYING && framesNow != null;
		int sourceScale = fromFrames ? l.keptScale : poster.width() / 64;
		if (sourceScale <= 0 || !fromFrames && (poster.height() != sourceScale * 32 || poster.width() != sourceScale * 64)) {
			return null;
		}
		int count = fromFrames ? framesNow.length : 1;
		// The pixels it is shown at, rounded up (never fewer texels than screen pixels: linear filtering then only ever
		// shrinks a little, which neither blurs nor shimmers).
		int scale = Math.max(1, (int) Math.ceil(unitPixels - 0.05F));
		while (scale > 1 && CapeFrames.bytes(count, scale) > PREVIEW_BYTES) {
			scale--;
		}
		if (scale >= sourceScale) {
			// Shown at least as large as the art: the worn texture, its full-size level, is exactly that (nearest, pixel-sharp).
			return null;
		}
		Sharp<T> s = sharp;
		if (s == null || s.loaded != l || s.fromFrames != fromFrames || s.scale != scale) {
			if (s != null && s != sharpShown) {
				s.cancelled.set(true);
			}
			s = new Sharp<>(l, fromFrames, sourceScale, scale);
			sharp = s;
			// Frames on the GPU only (their heap copies freed): the preview's are decoded again from the strips' files.
			startSharp(s, fromFrames && !l.cpuReleased ? framesNow : null, poster);
		}
		if (s.failed) {
			return null;
		}
		if (s.texture == null && s.frames != null) {
			T t;
			try {
				t = textures.uploadPreview("store-capes/preview-" + ++sharpSerial, 64 * scale, 32 * scale);
			} catch (RuntimeException e) {
				FlintLog.LOGGER.warn("Flint Store capes: the preview's texture couldn't be made; it draws the worn one", e);
				t = null;
			}
			if (t == null) {
				sharpOff = true;
				dropSharp();
				return null;
			}
			s.texture = t;
			Sharp<T> was = sharpShown;
			sharpShown = s;
			if (was != null && was != s && was.texture != null) {
				// No longer handed out (this frame draws the new one).
				textures.release(was.texture);
				was.texture = null;
			}
		}
		Sharp<T> shown = sharpShown;
		int[][] frames = shown == null ? null : shown.frames;
		T texture = shown == null ? null : shown.texture;
		if (shown == null || shown.loaded != l || frames == null || texture == null) {
			return null;
		}
		int f = shown.fromFrames && l.animation != null ? l.animation.frameAt(epochMillis) : 0;
		if (f < 0 || f >= frames.length) {
			f = 0;
		}
		if (f != shown.shown) {
			long start = System.nanoTime();
			try {
				textures.writePreview(texture, frames[f], CapeAnimation.ATLAS_WIDTH * shown.scale, CapeAnimation.ATLAS_HEIGHT * shown.scale);
			} catch (RuntimeException e) {
				FlintLog.LOGGER.warn("Flint Store capes: the preview's frame couldn't be written; it draws the worn texture", e);
				sharpOff = true;
				dropSharp();
				return null;
			}
			shown.shown = f;
			sharpWriteNanos += System.nanoTime() - start;
			if (++sharpWrites % 240 == 0) {
				FlintLog.LOGGER.info("Flint Store capes: preview frame writes of {}x{}: {} µs on average", CapeAnimation.ATLAS_WIDTH * shown.scale,
					CapeAnimation.ATLAS_HEIGHT * shown.scale, sharpWriteNanos / 1000 / sharpWrites);
			}
		}
		return texture;
	}

	// ---------- the Store's featured hero: a cape shown whole ----------

	/** Hero previews kept at once (each banner's cape, as its poster and as its frames): a banner change never waits. */
	private static final int STEADY_KEPT = 6;
	@SuppressWarnings("unchecked")
	private final @Nullable Sharp<T>[] steady = (Sharp<T>[]) new Sharp<?>[STEADY_KEPT];
	private final long[] steadyUsed = new long[STEADY_KEPT];

	/**
	 * The Store's featured hero: {@link #preview} that never shows an animation part-loaded. Null until the cape can be shown
	 * whole. Drawn smaller than its art, it is the art made at the size it is shown ({@link Sharp}: area-averaged on the
	 * preview's worker, no mipmaps), the poster's until every frame is decoded, then the frames', each the wall clock's
	 * ({@link CapeAnimation#frameAt}: none skipped, no drift). Drawn at its art's size or larger, it is the worn texture (its
	 * full-size level, nearest), advanced only once every frame is in. Several are kept (every banner's), so a banner change
	 * shows the next one at once. {@code draw} false: only made ready (a banner not shown yet; its frame isn't written). Game
	 * thread; allocation-free once made.
	 */
	public @Nullable T steadyPreview(String sha256, CapePng.Image poster, @Nullable CapeAnimation animation, long epochMillis, float unitPixels,
		boolean draw) {
		Loaded<T> l = local(sha256, poster, animation, now);
		if (l == null) {
			return null;
		}
		if (l.state == READY || !readyFrames.isEmpty() || !results.isEmpty() || !frameResults.isEmpty()) {
			upload(1);
		}
		T texture = l.texture;
		if (texture == null || assets.get(l.key) != l) {
			return null;
		}
		if (l.animation != null && (l.frames == FRAMES_NONE || l.frames == FRAMES_WAITING)) {
			wantFrames(l, now);
		}
		boolean whole = l.animation == null || l.frames == FRAMES_PLAYING && l.complete;
		int[][] framesNow = l.pixels;
		boolean fromFrames = l.animation != null && whole && framesNow != null;
		int sourceScale = fromFrames ? l.keptScale : poster.width() / 64;
		boolean shaped = sourceScale > 0 && (fromFrames || poster.height() == sourceScale * 32 && poster.width() == sourceScale * 64);
		int count = fromFrames ? framesNow.length : 1;
		int scale = Math.max(1, (int) Math.ceil(unitPixels - 0.05F));
		while (scale > 1 && CapeFrames.bytes(count, scale) > PREVIEW_BYTES) {
			scale--;
		}
		if (sharpOff || WORN_PREVIEW || !shaped || unitPixels <= 0 || scale >= sourceScale) {
			// At its art's size or larger: the worn texture's full-size level is exactly that (nearest, pixel-sharp). It
			// keeps the poster until every frame is in.
			if (draw && l.animation != null && whole) {
				l.drawnAt = epochMillis;
				frameMillis = epochMillis;
				play(l, epochMillis);
			}
			return texture;
		}
		Sharp<T> s = steadyFind(l, fromFrames, scale, sourceScale, fromFrames && !l.cpuReleased ? framesNow : null, poster);
		Sharp<T> shown = s == null || s.failed ? null : steadyTextured(s);
		if (shown != null && fromFrames) {
			// The frames are up: the poster's stand-in goes.
			steadyDrop(l, false);
		} else if (shown == null && fromFrames) {
			// The frames are being made (or couldn't be): the poster stands in (made first if it isn't).
			int posterScale = poster.width() / 64;
			if (posterScale > scale && poster.width() == posterScale * 64 && poster.height() == posterScale * 32) {
				Sharp<T> still = steadyFind(l, false, scale, posterScale, null, poster);
				shown = still == null || still.failed ? null : steadyTextured(still);
			}
		}
		if (shown == null) {
			return null;
		}
		if (draw) {
			int[][] frames = shown.frames;
			T into = shown.texture;
			if (frames == null || into == null) {
				return null;
			}
			int f = shown.fromFrames && l.animation != null ? l.animation.frameAt(epochMillis) : 0;
			if (f < 0 || f >= frames.length) {
				f = 0;
			}
			if (f != shown.shown) {
				try {
					textures.writePreview(into, frames[f], CapeAnimation.ATLAS_WIDTH * shown.scale, CapeAnimation.ATLAS_HEIGHT * shown.scale);
				} catch (RuntimeException e) {
					FlintLog.LOGGER.warn("Flint Store capes: the hero's frame couldn't be written", e);
					shown.failed = true;
					return null;
				}
				shown.shown = f;
			}
		}
		return shown.texture;
	}

	/**
	 * The kept hero preview of {@code l} ({@code fromFrames}, at {@code scale}), marked used; else a new one started on the
	 * preview's worker (the least recently used one goes). Game thread.
	 */
	private @Nullable Sharp<T> steadyFind(Loaded<T> l, boolean fromFrames, int scale, int sourceScale, int @Nullable [][] source,
		CapePng.Image poster) {
		long at = System.nanoTime();
		int free = -1;
		int lru = -1;
		for (int i = 0; i < STEADY_KEPT; i++) {
			Sharp<T> s = steady[i];
			if (s != null && s.loaded == l && s.fromFrames == fromFrames && s.scale == scale) {
				steadyUsed[i] = at;
				return s;
			}
			if (s == null) {
				if (free < 0) {
					free = i;
				}
			} else if (lru < 0 || steadyUsed[i] < steadyUsed[lru]) {
				lru = i;
			}
		}
		if (sourceScale <= 0) {
			return null;
		}
		int oldest = free >= 0 ? free : lru;
		steadyRelease(oldest);
		Sharp<T> s = new Sharp<>(l, fromFrames, sourceScale, scale);
		steady[oldest] = s;
		steadyUsed[oldest] = at;
		startSharp(s, source, poster);
		return s;
	}

	/** {@code s} with its texture made once its frames are (null meanwhile). Game thread. */
	private @Nullable Sharp<T> steadyTextured(Sharp<T> s) {
		if (s.texture == null && s.frames != null && !s.failed) {
			try {
				s.texture = textures.uploadPreview("store-capes/hero-" + ++sharpSerial, 64 * s.scale, 32 * s.scale);
			} catch (RuntimeException e) {
				FlintLog.LOGGER.warn("Flint Store capes: the hero's texture couldn't be made", e);
			}
			if (s.texture == null) {
				s.failed = true;
			}
		}
		return s.texture != null ? s : null;
	}

	/** Lets go of {@code l}'s kept hero preview made from its poster ({@code fromFrames} false) or its frames. */
	private void steadyDrop(Loaded<T> l, boolean fromFrames) {
		for (int i = 0; i < STEADY_KEPT; i++) {
			Sharp<T> s = steady[i];
			if (s != null && s.loaded == l && s.fromFrames == fromFrames) {
				steadyRelease(i);
			}
		}
	}

	private void steadyRelease(int i) {
		Sharp<T> s = steady[i];
		if (s != null) {
			s.cancelled.set(true);
			if (s.texture != null) {
				textures.release(s.texture);
				s.texture = null;
			}
			steady[i] = null;
		}
	}

	/** The hero previews not drawn or made ready for {@link #PREVIEW_IDLE_NANOS} go (all of them when {@code all}). */
	private void steadyIdle(boolean all) {
		long at = System.nanoTime();
		for (int i = 0; i < STEADY_KEPT; i++) {
			if (steady[i] != null && (all || at - steadyUsed[i] > PREVIEW_IDLE_NANOS)) {
				steadyRelease(i);
			}
		}
	}

	/** Makes {@code s}'s frames on the preview's worker: each frame (or the poster's cape) area-averaged to its scale. */
	private void startSharp(Sharp<T> s, int @Nullable [][] source, CapePng.Image poster) {
		Executor worker = sharpWorker;
		if (worker == null) {
			worker = Executors.newSingleThreadExecutor(r -> {
				Thread thread = new Thread(r, "Flint cape preview");
				thread.setDaemon(true);
				thread.setPriority(Thread.NORM_PRIORITY - 1);
				return thread;
			});
			sharpWorker = worker;
		}
		CapeFrames.Layout layout = textures.frameLayout();
		String what = s.loaded.asset.toString();
		try {
			worker.execute(() -> {
				if (s.cancelled.get()) {
					return;
				}
				long began = System.nanoTime();
				int from = s.sourceScale;
				int to = s.scale;
				int sw = CapeAnimation.ATLAS_WIDTH * from;
				int sh = CapeAnimation.ATLAS_HEIGHT * from;
				int dw = CapeAnimation.ATLAS_WIDTH * to;
				int dh = CapeAnimation.ATLAS_HEIGHT * to;
				try {
					int[][] out;
					if (source != null) {
						int[][] made = new int[source.length][];
						// The frames side by side on the shared pool's threads (an HD animation's 60 took a second on one thread).
						java.util.stream.IntStream.range(0, source.length).parallel().forEach(i -> {
							if (!s.cancelled.get()) {
								made[i] = CapeFrames.area(source[i], sw, sh, layout, dw, dh);
							}
						});
						if (s.cancelled.get()) {
							return;
						}
						out = made;
					} else if (s.fromFrames) {
						out = previewFromStrips(s, layout, sw, sh, dw, dh);
						if (out == null) {
							return;
						}
					} else {
						int[] argb = poster.argb();
						int pw = poster.width();
						int[] region = new int[sw * sh];
						for (int y = 0; y < sh; y++) {
							for (int x = 0; x < sw; x++) {
								region[y * sw + x] = layout.from(argb[y * pw + x]);
							}
						}
						out = new int[][] {CapeFrames.area(region, sw, sh, layout, dw, dh)};
					}
					s.frames = out;
					FlintLog.LOGGER.info("Flint Store capes: the preview of {} made at {} px per unit from {} ({} {}) in {} ms", what, to, from,
						out.length, source != null ? "frames" : s.fromFrames ? "frames decoded again" : "poster", (System.nanoTime() - began) / 1_000_000);
				} catch (Exception | OutOfMemoryError e) {
					if (e instanceof InterruptedException) {
						Thread.currentThread().interrupt();
					}
					s.failed = true;
				}
			});
		} catch (RejectedExecutionException e) {
			s.failed = true;
		}
	}

	/**
	 * The preview's frames for an animation whose frames are on the GPU only ({@link Loaded#cpuReleased}): its strips read again
	 * (the disk cache, else downloaded and checked), cut and bled as {@link StripsLoad} does, each frame made small at once (one
	 * strip at full size in memory at a time). The same frames as from the heap copies. Null: cancelled. Preview's worker.
	 */
	private int @Nullable [][] previewFromStrips(Sharp<T> s, CapeFrames.Layout layout, int sw, int sh, int dw, int dh) throws Exception {
		Loaded<T> l = s.loaded;
		CapeAnimation animation = l.animation;
		boolean smooth = l.smooth;
		int[][] made = new int[animation.frameCount()][];
		int[][] full = new int[animation.frameCount()][];
		for (int strip = 0; strip < animation.strips().size(); strip++) {
			if (s.cancelled.get()) {
				return null;
			}
			CapeAnimation.Strip st = animation.strips().get(strip);
			byte[] bytes = fetch(st.sha256(), CapeAnimation.MAX_STRIP_BYTES, () -> client.download(st), "preview strip");
			int height = st.frames() * animation.frameHeight();
			CapePng.Image image = stripImage(st, bytes, animation.frameWidth(), height);
			if (image.width() != animation.frameWidth() || image.height() != height) {
				throw new Mismatch("strip " + strip + " is " + image.width() + "x" + image.height() + ", not the size the Store gave");
			}
			int first = animation.firstFrame(strip);
			CapeFrames.slice(image.argb(), animation.scale(), first, st.frames(), l.keptScale, layout, full);
			java.util.stream.IntStream.range(first, first + st.frames()).parallel().forEach(i -> {
				if (!s.cancelled.get()) {
					int[] frame = smooth ? CapeSampling.bleed(full[i], sw, sh, layout.from(0xFF000000)) : full[i];
					made[i] = CapeFrames.area(frame, sw, sh, layout, dw, dh);
				}
				full[i] = null;
			});
		}
		return s.cancelled.get() ? null : made;
	}

	/** The preview's frames and texture go (the window closed, or no preview textures here). */
	private void dropSharp() {
		Sharp<T> s = sharp;
		if (s != null) {
			s.cancelled.set(true);
		}
		Sharp<T> shown = sharpShown;
		if (shown != null && shown.texture != null) {
			textures.release(shown.texture);
			shown.texture = null;
		}
		if (s != null && s.texture != null) {
			textures.release(s.texture);
			s.texture = null;
		}
		sharp = null;
		sharpShown = null;
	}

	/** A pick's asset has no address: it is never downloaded. */
	private static final java.net.URI LOCAL = java.net.URI.create("flint-local:cape");

	// ---------- the loader thread ----------

	/** Reads (cache) or downloads {@code asset}, checks its hash and size, and decodes it. Loader thread. */
	private Result load(String key, Asset asset) {
		try {
			byte[] bytes = fetch(asset.sha256(), StoreCosmeticsClient.MAX_ASSET_BYTES, () -> client.download(asset), "cape");
			// An HD cape larger than the game draws capes at is box-downscaled here (loader thread), never refused.
			CapePng.Image image = CapePng.decode(bytes, StoreCosmeticsClient.MAX_CAPE_WIDTH, StoreCosmeticsClient.MAX_CAPE_HEIGHT);
			if (image.width() != asset.width() || image.height() != asset.height()) {
				return new Result(key, null, true, "it is " + image.width() + "x" + image.height() + ", not the size the Store gave");
			}
			store(asset.sha256(), bytes);
			CapePng.Image fitted = CapePng.fit(image, StoreCosmeticsClient.MAX_CAPE_WIDTH, StoreCosmeticsClient.MAX_CAPE_HEIGHT);
			// HD art or pixel art, decided once here from its pixels (CapeSampling); HD art's transparent edges take their
			// neighbours' colour, so linear filtering draws no dark halo there.
			boolean smooth = CapeSampling.smooth(fitted.argb(), fitted.width(), fitted.height());
			if (smooth) {
				fitted = new CapePng.Image(fitted.width(), fitted.height(), CapeSampling.bleed(fitted.argb(), fitted.width(), fitted.height(), 0xFF000000));
			}
			// A still HD cape of 8 to 16 px per unit: uploaded doubled texel for texel, crisp up close (CapeSampling.doubles).
			if (CapeSampling.doubles(fitted.width(), fitted.height(), smooth, asset.animation() != null)) {
				fitted = new CapePng.Image(fitted.width() * 2, fitted.height() * 2, CapeSampling.doubled(fitted.argb(), fitted.width(), fitted.height()));
			}
			// Off the game's thread: the texture's own layout and mipmap levels, and whether it has elytra art.
			int[] prepared = textures.prepareStill(fitted.argb(), fitted.width(), fitted.height());
			boolean wings = hasWings(fitted.width(), fitted.height(), fitted.argb());
			return new Result(key, fitted, false, "", smooth, prepared, wings);
		} catch (Exception e) {
			Failure failure = failure(e);
			return new Result(key, null, failure.refused(), failure.reason());
		}
	}

	private record Failure(boolean refused, String reason) {
	}

	/** Why a load failed, and whether that is worth trying again soon (offline, a timeout) or not (a refused file). */
	private static Failure failure(Exception e) {
		if (e instanceof Mismatch) {
			return new Failure(true, e.getMessage());
		}
		if (e instanceof CapePng.Refused) {
			return new Failure(true, "not a usable PNG: " + e.getMessage());
		}
		if (e instanceof ExecutionException) {
			Throwable cause = e.getCause();
			if (cause instanceof StoreCosmeticsClient.Refused) {
				return new Failure(true, cause.getMessage());
			}
			return new Failure(false, StoreCosmeticsClient.offline(e) ? "offline" : String.valueOf(cause));
		}
		if (e instanceof TimeoutException) {
			return new Failure(false, "timed out");
		}
		if (e instanceof InterruptedException) {
			Thread.currentThread().interrupt();
			return new Failure(false, "interrupted");
		}
		return new Failure(false, String.valueOf(e));
	}

	/**
	 * The file of hash {@code sha256}: the disk cache's copy while it still hashes to it (one that doesn't is deleted), else
	 * downloaded and checked. Loader thread.
	 */
	private byte[] fetch(String sha256, int maxBytes, Supplier<CompletableFuture<byte[]>> download, String what)
		throws ExecutionException, TimeoutException, InterruptedException, Mismatch {
		CompletableFuture<byte[]> ahead = inflight.get(sha256);
		if (ahead != null) {
			// Already downloading (a prefetch): that download, checked and kept in the cache when it is done. Failed, it is
			// tried again below (and its failure told as any download's).
			try {
				byte[] bytes = ahead.get(30, TimeUnit.SECONDS);
				if (bytes.length <= maxBytes) {
					return bytes;
				}
			} catch (ExecutionException e) {
				// Below.
			}
		}
		byte[] cached = cache == null ? null : cache.read(sha256, maxBytes);
		if (cached != null) {
			return cached;
		}
		byte[] bytes = download.get().get(30, TimeUnit.SECONDS);
		if (!sha256(bytes).equals(sha256)) {
			throw new Mismatch("its SHA-256 doesn't match the Store's");
		}
		if (cache != null) {
			cache.downloaded(sha256, bytes.length, what);
		}
		return bytes;
	}

	/**
	 * An animated cape's strips, loaded one per loader task (a poster asked for meanwhile is loaded between two strips): each
	 * read or downloaded and checked as a texture, decoded at exactly the size the manifest gives, cut into frames at the kept
	 * scale. Streams (owner round 13): each strip's frames are posted as soon as they are cut, so the cape plays once the
	 * first is in; once a strip's bytes are here, the next {@value #AHEAD} download meanwhile ({@link #prefetch}). Posts the
	 * first failure; posts nothing once cancelled.
	 */
	private final class StripsLoad implements Runnable {
		private final String key;
		private final CapeAnimation animation;
		private final int keptScale;
		private final CapeFrames.Layout layout;
		private final AtomicBoolean cancelled;
		private final String what;
		private final int[][] pixels;
		/** HD art ({@link Loaded#smooth}): every frame's transparent edges take their neighbours' colour ({@link CapeSampling#bleed}). */
		private final boolean smooth;
		private int strip;

		StripsLoad(String key, CapeAnimation animation, int keptScale, CapeFrames.Layout layout, AtomicBoolean cancelled, String what,
			boolean smooth) {
			this.what = what;
			this.smooth = smooth;
			this.key = key;
			this.animation = animation;
			this.keptScale = keptScale;
			this.layout = layout;
			this.cancelled = cancelled;
			this.pixels = new int[animation.frameCount()][];
		}

		@Override
		public void run() {
			if (cancelled.get()) {
				return;
			}
			try {
				CapeAnimation.Strip s = animation.strips().get(strip);
				byte[] bytes = fetch(s.sha256(), CapeAnimation.MAX_STRIP_BYTES, () -> client.download(s), what);
				for (int k = strip + 1; k <= strip + AHEAD && k < animation.strips().size(); k++) {
					prefetch(animation.strips().get(k), false);
				}
				int height = s.frames() * animation.frameHeight();
				long decodeStart = System.nanoTime();
				CapePng.Image image = stripImage(s, bytes, animation.frameWidth(), height);
				if (PIXEL_LOG) {
					logStripPixels(strip, s, bytes.length, System.nanoTime() - decodeStart, image.argb());
				}
				if (image.width() != animation.frameWidth() || image.height() != height) {
					throw new Mismatch("strip " + strip + " is " + image.width() + "x" + image.height() + ", not the size the Store gave");
				}
				CapeFrames.slice(image.argb(), animation.scale(), animation.firstFrame(strip), s.frames(), keptScale, layout, pixels);
				// Here, off the game's thread: whatever the engine wants ready for a frame change (its mipmap levels).
				for (int k = 0, first = animation.firstFrame(strip); k < s.frames(); k++) {
					if (cancelled.get()) {
						return;
					}
					int fw = CapeAnimation.ATLAS_WIDTH * keptScale;
					int fh = CapeAnimation.ATLAS_HEIGHT * keptScale;
					int[] frame = smooth ? CapeSampling.bleed(pixels[first + k], fw, fh, layout.from(0xFF000000)) : pixels[first + k];
					pixels[first + k] = textures.prepare(frame, fw, fh);
				}
				store(s.sha256(), bytes);
				int first = animation.firstFrame(strip);
				frameResults.add(new FramesResult(key, cancelled, first, Arrays.copyOfRange(pixels, first, first + s.frames()),
					strip + 1 == animation.strips().size(), false, ""));
			} catch (Exception e) {
				Failure failure = failure(e);
				frameResults.add(new FramesResult(key, cancelled, 0, null, false, failure.refused(), "strip " + strip + ": " + failure.reason()));
				return;
			}
			if (++strip == animation.strips().size()) {
				return;
			}
			try {
				loader.execute(this);
			} catch (RejectedExecutionException e) {
				frameResults.add(new FramesResult(key, cancelled, 0, null, false, false, "the loader is closed"));
			}
		}
	}

	/**
	 * QA ({@code -Dflint.capes.pixelLog=true}): each animated strip decoded is logged with its format, size, decode time and a
	 * SHA-256 of its decoded pixels, so a WebP copy and its PNG can be checked to give the very same frames in game.
	 */
	private static final boolean PIXEL_LOG = Boolean.getBoolean("flint.capes.pixelLog");

	private static void logStripPixels(int index, CapeAnimation.Strip s, int bytes, long nanos, int[] argb) {
		try {
			java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
			java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(argb.length * 4);
			buf.asIntBuffer().put(argb);
			md.update(buf.array());
			FlintLog.LOGGER.info("Flint Store capes: strip {} {} ({} bytes) decoded in {} ms, pixels {}", index, s.webp() ? "webp" : "png", bytes,
				nanos / 1_000_000, java.util.HexFormat.of().formatHex(md.digest(), 0, 8));
		} catch (java.security.NoSuchAlgorithmException e) {
			// Not on any Java Flint runs on.
		}
	}

	/** Strips downloaded ahead of their decode at once for one animation. */
	static final int AHEAD = 3;
	/** Downloads ahead (strips a decode will want, tiles on screen) at most at once, all together. */
	static final int MAX_PREFETCHES = 8;
	/** Downloads under way ahead of their use, by SHA-256: {@link #fetch} takes one over instead of downloading again. */
	private final java.util.concurrent.ConcurrentHashMap<String, CompletableFuture<byte[]>> inflight = new java.util.concurrent.ConcurrentHashMap<>();

	/**
	 * Downloads strip {@code s} into the shared cache ahead of its use (owner round 13: a cape moves within a second), unless it
	 * is there or on its way: checked against its SHA-256 like any download and kept, without decoding it. {@code background}:
	 * not wanted yet (a tile on screen), so only while fewer than {@link #MAX_PREFETCHES} are under way. Any thread; true when it
	 * is cached or on its way.
	 */
	public boolean prefetch(CapeAnimation.Strip s, boolean background) {
		String sha = s.sha256();
		if (inflight.containsKey(sha) || cache != null && cache.has(sha)) {
			return true;
		}
		if (background && inflight.size() >= MAX_PREFETCHES) {
			return false;
		}
		CompletableFuture<byte[]> started = new CompletableFuture<>();
		if (inflight.putIfAbsent(sha, started) != null) {
			return true;
		}
		CompletableFuture<byte[]> download;
		try {
			download = client.download(s);
		} catch (RuntimeException e) {
			inflight.remove(sha, started);
			started.completeExceptionally(e);
			return false;
		}
		download.whenComplete((bytes, error) -> {
			try {
				if (error != null) {
					started.completeExceptionally(error);
				} else if (!sha256(bytes).equals(sha)) {
					started.completeExceptionally(new Mismatch("its SHA-256 doesn't match the Store's"));
				} else {
					if (cache != null) {
						cache.downloaded(sha, bytes.length, "strip ahead");
					}
					store(sha, bytes);
					started.complete(bytes);
				}
			} catch (RuntimeException e) {
				started.completeExceptionally(e);
			} finally {
				inflight.remove(sha, started);
			}
		});
		return true;
	}

	/** Keeps a verified file in the cache unless it is there (best effort, atomically: a half-written file is never read). */
	private void store(String sha256, byte[] bytes) {
		if (cache != null) {
			cache.put(sha256, bytes);
		}
	}

	/** Keeps the cache within its size (the least recently used go) and removes leftovers. Loader thread. */
	private void pruneCache() {
		if (cache != null) {
			cache.prune();
		}
	}

	static String sha256(byte[] bytes) {
		return AssetCache.sha256(bytes);
	}

	/** The players {@link #update} keeps entries for (tests). */
	Set<UUID> known() {
		return new HashSet<>(entries.keySet());
	}

	/** Every animated cape's frames, loaded or being loaded (tests). */
	long framesInMemory() {
		return frameBytes();
	}

	/** How many frames were written to textures so far (tests, the dev tour). */
	long frameWrites() {
		return frameWrites;
	}
}

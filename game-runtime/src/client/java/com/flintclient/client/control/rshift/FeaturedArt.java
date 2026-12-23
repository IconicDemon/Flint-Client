package com.flintclient.client.control.rshift;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.feature.CapeFrames;
import com.flintclient.client.control.feature.CapePng;
import com.flintclient.client.control.feature.StoreCapes;
import com.flintclient.client.control.store.CapeAnimation;
import com.flintclient.client.control.store.StoreEndpoint;
import com.flintclient.client.control.store.WebpLossless;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.jspecify.annotations.Nullable;

/**
 * The Store's own picture for Home's Featured card (the catalog item's {@code featuredArt}, as the Flint app checked it): the
 * cape worn, seen from behind, on a transparent ground, one file per frame (lossless WebP, or PNG), each checked against its
 * SHA-256 and size and kept in the Store capes' disk cache ({@link StoreCapes#strip}). Its frames are decoded one at a time on
 * a worker and made at the size the card shows them (never all full-size in memory), into one texture uploaded once; until
 * every frame is in, the card shows the cape's front instead (never a part-loaded animation). Render thread unless said.
 */
final class FeaturedArt {
	/** The frames at the card's size, together, at most (GPU memory; the heap holds them only until the upload). */
	static final long ATLAS_BYTES = 24L * 1024 * 1024;
	/** The texture's side at most (every graphics card takes it). */
	static final int MAX_SIDE = 4096;
	/** A frame's side at most, and frames at most. */
	static final int MAX_FRAME_SIDE = 2048;
	static final int MAX_FRAMES = CapeAnimation.MAX_FRAMES;

	private static final int NONE = 0;
	private static final int LOADING = 1;
	private static final int FAILED = 2;
	/** A new card size starts the frames made again only once it has held this long (a window edge dragged, F11, Menu size). */
	static final long SETTLE_NANOS = 300_000_000L;
	/** A worker whose card hasn't been drawn for this long (the menu closed, another page open) stops and is started again later. */
	static final long ABANDONED_NANOS = 1_000_000_000L;

	/** One uploaded set of frames: its texture (registered as {@code path}) and how the frames sit in it. */
	record Atlas(String key, String path, Texture texture, int w, int h, int cols, int atlasW, int atlasH) {
	}

	/**
	 * The textures these cards uploaded, by path, the newest each (render thread). Uploading again under a path replaces the
	 * texture registered there, and giving back a texture frees whatever its path holds, so only the newest is ever given
	 * back ({@link #free}): an older Home's card can never free a newer one's frames.
	 */
	private static final Map<String, Texture> LIVE = new HashMap<>();

	/**
	 * The frames last made, kept for the session (render thread): every Right Shift open builds a new Home, whose card then
	 * draws these at once instead of reading and decoding every frame again. Replaced (and the old texture given back) when
	 * another item's or another size's frames are up.
	 */
	private static @Nullable Atlas cached;
	/** The still last uploaded (one at a time, whichever card it was for). */
	private static @Nullable Texture cachedStill;
	private static String cachedStillPath = "";
	/** One worker for every card: frames are made one set at a time, a superseded set stops at its next frame. */
	private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "Flint featured picture");
		t.setDaemon(true);
		t.setPriority(Thread.NORM_PRIORITY - 1);
		return t;
	});

	final String key;
	final int frameW;
	final int frameH;
	final int[] durations;
	final List<CapeAnimation.Strip> strips;
	private final long total;

	private int state = NONE;
	/** What this card draws (its own upload or the cached one); null until the first set is up. */
	private volatile @Nullable Atlas shown;
	/** The set being made: its size and layout. */
	private int jobW;
	private int jobH;
	private int jobCols;
	private int jobAtlasW;
	private int jobAtlasH;
	private boolean jobSmooth;
	private volatile int @Nullable [] pixels;
	private volatile boolean failed;
	/** The worker stopped because the card wasn't drawn (started again when it is). */
	private volatile boolean stale;
	/** Bumped by each start and release: a worker from before writes nothing and stops at its next frame. */
	private volatile int generation;
	/** When the card was last drawn (System.nanoTime), read by the worker. */
	private volatile long drawnAt;
	private final Settle settle = new Settle();
	/** Its first frame alone, shown (still) while the rest come in; then the whole set takes over. */
	private volatile int @Nullable [] firstPixels;
	private @Nullable Texture first;
	private String firstPath = "";

	private FeaturedArt(String key, int frameW, int frameH, int[] durations, List<CapeAnimation.Strip> strips) {
		this.key = key;
		this.frameW = frameW;
		this.frameH = frameH;
		this.durations = durations;
		this.strips = strips;
		long sum = 0;
		for (int d : durations) {
			sum += Math.max(0, d);
		}
		this.total = sum;
	}

	/**
	 * {@code json} ({@code frame_width}, {@code frame_height}, {@code frame_count}, {@code durations_ms}, {@code strips}: one
	 * file per frame, each {@code url}, {@code sha256}, {@code bytes}, {@code frames} 1) checked whole, its addresses ones
	 * {@code endpoint} allows; null otherwise (the card crops the cape's front). Other fields are ignored. Pure.
	 */
	static @Nullable FeaturedArt parse(String id, @Nullable JsonObject json, @Nullable StoreEndpoint endpoint) {
		if (json == null || endpoint == null) {
			return null;
		}
		try {
			int w = whole(json.get("frame_width"));
			int h = whole(json.get("frame_height"));
			int n = whole(json.get("frame_count"));
			JsonElement d = json.get("durations_ms");
			JsonElement s = json.get("strips");
			if (w < 1 || h < 1 || w > MAX_FRAME_SIDE || h > MAX_FRAME_SIDE || n < 1 || n > MAX_FRAMES || d == null || !d.isJsonArray() || s == null
				|| !s.isJsonArray()) {
				return null;
			}
			JsonArray durations = d.getAsJsonArray();
			JsonArray files = s.getAsJsonArray();
			if (durations.size() != n || files.size() != n) {
				return null;
			}
			int[] ms = new int[n];
			List<CapeAnimation.Strip> list = new ArrayList<>(n);
			for (int i = 0; i < n; i++) {
				ms[i] = whole(durations.get(i));
				if (ms[i] < 0 || ms[i] > 60_000 || !files.get(i).isJsonObject()) {
					return null;
				}
				CapeAnimation.Strip strip = CapeAnimation.parseStrip(files.get(i).getAsJsonObject(), endpoint);
				if (strip == null || strip.frames() != 1) {
					return null;
				}
				list.add(strip);
			}
			return new FeaturedArt(id + ":" + n + ":" + list.get(0).sha256(), w, h, ms, List.copyOf(list));
		} catch (RuntimeException e) {
			return null;
		}
	}

	/** A whole number 0 to 2^31 - 1, else -1. */
	private static int whole(@Nullable JsonElement e) {
		if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
			return -1;
		}
		double v = e.getAsDouble();
		return v >= 0 && v <= Integer.MAX_VALUE && v == Math.rint(v) ? (int) v : -1;
	}

	/** The frame shown at {@code epochMillis} (the wall clock: every game shows the same frame). Pure. */
	int frameAt(long epochMillis) {
		if (durations.length <= 1 || total <= 0) {
			return 0;
		}
		long t = Math.floorMod(epochMillis, total);
		for (int i = 0; i < durations.length; i++) {
			t -= durations[i];
			if (t < 0) {
				return i;
			}
		}
		return durations.length - 1;
	}

	/**
	 * The size a {@code fw} x {@code fh} picture is drawn at in {@code aw} x {@code ah} pixels, whole: enlarged by a whole
	 * factor only (pixel art, nearest); shrunk by k/32 (the Store's figure is 32 px per skin pixel, so each comes out k
	 * pixels, crisp), or, too small for that, just to fit. Pure.
	 */
	static int[] fit(int fw, int fh, int aw, int ah) {
		float s = Math.min(aw / (float) fw, ah / (float) fh);
		if (s >= 1) {
			s = (float) Math.floor(s);
		} else if (s * 32 >= 1) {
			s = (float) Math.floor(s * 32) / 32;
		}
		return new int[] {Math.max(1, Math.round(fw * s)), Math.max(1, Math.round(fh * s))};
	}

	/** {@link #fit}, made smaller until every frame fits {@link #ATLAS_BYTES} and one texture of {@link #MAX_SIDE}. Pure. */
	static int[] made(int fw, int fh, int n, int aw, int ah) {
		int[] size = fit(fw, fh, aw, ah);
		int w = size[0];
		int h = size[1];
		while (w > 1 && h > 1) {
			int c = Math.max(1, Math.min(n, MAX_SIDE / w));
			long rows = (n + c - 1) / c;
			if ((long) n * w * h * 4 <= ATLAS_BYTES && rows * h <= MAX_SIDE && w <= MAX_SIDE) {
				break;
			}
			w = Math.max(1, w * 9 / 10);
			h = Math.max(1, h * 9 / 10);
		}
		return new int[] {w, h};
	}

	/**
	 * Draws the frame now centred on ({@code cx}, {@code cy}) within {@code aw} x {@code ah} pixels: true when it did; false
	 * while its frames are being made, or when they couldn't be (the card then draws the cape's front). While the card
	 * changes size the frames already made are drawn at the new size, and made again once the size has held
	 * {@link #SETTLE_NANOS}.
	 */
	boolean draw(Canvas c, int cx, int cy, int aw, int ah, long epochMillis) {
		if (aw < 8 || ah < 8) {
			return false;
		}
		long now = System.nanoTime();
		drawnAt = now;
		int[] size = made(frameW, frameH, strips.size(), aw, ah);
		Atlas own = shown;
		if (own != null && own != cached) {
			// Another set replaced it (its texture is given back): not drawn again.
			shown = null;
		}
		if (shown == null && cached != null && cached.key().equals(key)) {
			// A new Home for the same item: the frames made before, at once.
			shown = cached;
		}
		if (state == LOADING) {
			collect();
		}
		if (state == LOADING && stale) {
			state = NONE;
		}
		Atlas a = shown;
		boolean fits = a != null && a.w() == size[0] && a.h() == size[1];
		boolean making = state == LOADING && jobW == size[0] && jobH == size[1];
		if (state != FAILED && !fits && !making) {
			// Nothing shown yet and nothing on its way: made at once. Otherwise once the new size has held.
			if (a == null && state == NONE || settle.due(size[0], size[1], now)) {
				settle.clear();
				start(size[0], size[1]);
			}
		} else {
			settle.clear();
		}
		if (a != null) {
			int f = Math.max(0, Math.min(strips.size() - 1, frameAt(epochMillis)));
			c.textureRegion(a.texture(), cx - size[0] / 2, cy - size[1] / 2, size[0], size[1], f % a.cols() * a.w(), f / a.cols() * a.h(), a.w(), a.h(),
				a.atlasW(), a.atlasH(), 0xFFFFFFFF);
			return true;
		}
		if (state != LOADING) {
			return false;
		}
		int[] one = firstPixels;
		if (first == null && one != null) {
			firstPixels = null;
			try {
				String path = "store/featured-first-" + Integer.toHexString(key.hashCode());
				Texture made = upload(path, jobW, jobH, one, jobSmooth);
				first = made;
				firstPath = path;
				// One still at a time, whichever card it was for.
				Texture before = cachedStill;
				if (before != null && before != made) {
					free(cachedStillPath, before);
				}
				cachedStill = made;
				cachedStillPath = path;
			} catch (RuntimeException | LinkageError e) {
				first = null;
			}
		}
		Texture still = first;
		if (still == null) {
			return false;
		}
		c.textureRegion(still, cx - size[0] / 2, cy - size[1] / 2, size[0], size[1], 0, 0, jobW, jobH, jobW, jobH, 0xFFFFFFFF);
		return true;
	}

	/** The worker's answer, once there: its frames uploaded (and kept for the next Home), or the failure. */
	private void collect() {
		int[] made = pixels;
		if (made != null) {
			pixels = null;
			try {
				String path = "store/featured-" + Integer.toHexString(key.hashCode());
				Texture t = upload(path, jobAtlasW, jobAtlasH, made, jobSmooth);
				Atlas up = new Atlas(key, path, t, jobW, jobH, jobCols, jobAtlasW, jobAtlasH);
				Atlas before = cached;
				cached = up;
				// Another item's frames before go (the same item's, at another size, were replaced by this upload already).
				if (before != null) {
					free(before.path(), before.texture());
				}
				shown = up;
				state = NONE;
				dropFirst();
			} catch (RuntimeException | LinkageError e) {
				FlintLog.LOGGER.warn("Flint home: the featured picture's texture couldn't be made; the cape shows instead", e);
				state = FAILED;
			}
		} else if (failed) {
			state = FAILED;
			dropFirst();
		}
	}

	/** Whether its frames are up (the card has real content to show). */
	boolean up() {
		return shown != null && shown == cached;
	}

	private void start(int w, int h) {
		StoreCapes<?> capes = StoreCapes.shared();
		if (capes == null) {
			return;
		}
		int n = strips.size();
		jobW = w;
		jobH = h;
		jobCols = Math.max(1, Math.min(n, MAX_SIDE / w));
		jobAtlasW = jobCols * w;
		jobAtlasH = (n + jobCols - 1) / jobCols * h;
		// Shrunk: averaged texels (smooth); at its size or a whole factor larger: nearest (pixel art stays crisp).
		jobSmooth = w < frameW;
		state = LOADING;
		failed = false;
		stale = false;
		pixels = null;
		dropFirst();
		int gen = ++generation;
		int cols = jobCols;
		int atlasW = jobAtlasW;
		int atlasH = jobAtlasH;
		try {
			WORKER.execute(() -> {
				try {
					int[] made = frames(capes, w, h, cols, atlasW, atlasH, gen);
					if (gen == generation) {
						pixels = made;
					}
				} catch (Cancelled e) {
					if (gen == generation) {
						stale = true;
					}
				} catch (Exception | LinkageError e) {
					FlintLog.LOGGER.info("Flint home: the featured picture couldn't be read ({}); the cape shows instead", e.toString());
					if (gen == generation) {
						failed = true;
					}
				}
			});
		} catch (RuntimeException e) {
			failed = true;
		}
	}

	/** Why a worker stopped early: its set was superseded or its card isn't drawn. Not a failure (nothing is logged). */
	private static final class Cancelled extends RuntimeException {
		Cancelled() {
			super(null, null, false, false);
		}
	}

	/** Worker: stops before the next frame when the set it makes is no longer wanted. */
	private void stillWanted(int gen) {
		if (gen != generation || System.nanoTime() - drawnAt > ABANDONED_NANOS) {
			throw new Cancelled();
		}
	}

	/** Worker: every frame read, checked, decoded and made {@code w} x {@code h}, one at a time, into the atlas (texture layout). */
	private int[] frames(StoreCapes<?> capes, int w, int h, int cols, int atlasW, int atlasH, int gen) throws Exception {
		stillWanted(gen);
		int[] atlas = new int[atlasW * atlasH];
		CapeFrames.Layout to = Texture.WRITE_LAYOUT;
		for (int i = 0; i < strips.size(); i++) {
			stillWanted(gen);
			CapeAnimation.Strip s = strips.get(i);
			byte[] bytes = capes.strip(s);
			CapePng.Image image = decode(bytes, frameW, frameH);
			if (image.width() != frameW || image.height() != frameH) {
				throw new IllegalStateException("frame " + i + " is " + image.width() + "x" + image.height());
			}
			int[] px = sized(image.argb(), frameW, frameH, w, h);
			int ox = i % cols * w;
			int oy = i / cols * h;
			for (int y = 0; y < h; y++) {
				int from = y * w;
				int at = (oy + y) * atlasW + ox;
				for (int x = 0; x < w; x++) {
					int argb = px[from + x];
					atlas[at + x] = to == CapeFrames.Layout.ARGB ? argb : to.from(argb);
				}
			}
			if (i == 0 && gen == generation && shown == null) {
				// Nothing shown yet: the first frame shows at once (still) while the others come in.
				int[] one = new int[w * h];
				for (int y = 0; y < h; y++) {
					System.arraycopy(atlas, (oy + y) * atlasW + ox, one, y * w, w);
				}
				firstPixels = one;
			}
		}
		return atlas;
	}

	/** A frame's file: lossless WebP ({@code RIFF....WEBP}) or PNG, which must be {@code w} x {@code h}. */
	static CapePng.Image decode(byte[] bytes, int w, int h) throws CapePng.Refused {
		boolean webp = bytes.length >= 12 && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F' && bytes[8] == 'W'
			&& bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P';
		return webp ? WebpLossless.decode(bytes, w, h) : CapePng.decode(bytes, w, h);
	}

	/** ARGB {@code src} ({@code sw} x {@code sh}) made {@code dw} x {@code dh}: as it is, a whole factor larger (nearest), else averaged. Pure. */
	static int[] sized(int[] src, int sw, int sh, int dw, int dh) {
		if (dw == sw && dh == sh) {
			return src;
		}
		if (dw > sw && dw % sw == 0 && dh % sh == 0 && dw / sw == dh / sh) {
			int k = dw / sw;
			int[] out = new int[dw * dh];
			for (int y = 0; y < dh; y++) {
				for (int x = 0; x < dw; x++) {
					out[y * dw + x] = src[(y / k) * sw + x / k];
				}
			}
			return out;
		}
		return CapeFrames.area(src, sw, sh, CapeFrames.Layout.ARGB, dw, dh);
	}

	/** Its still given back (its whole set is up, or it is made again). */
	private void dropFirst() {
		Texture f = first;
		first = null;
		firstPixels = null;
		if (f != null) {
			if (cachedStill == f) {
				cachedStill = null;
			}
			free(firstPath, f);
		}
	}

	/** {@link Texture#uploadFixed}, noted as the newest under {@code path}. */
	private static Texture upload(String path, int w, int h, int[] pixels, boolean smooth) {
		Texture t = Texture.uploadFixed(path, w, h, pixels, smooth);
		LIVE.put(path, t);
		return t;
	}

	/** Gives {@code t} back if it is still the newest under {@code path} (else that path already holds a newer one). */
	private static void free(String path, @Nullable Texture t) {
		if (t == null || LIVE.get(path) != t) {
			return;
		}
		LIVE.remove(path);
		try {
			t.release();
		} catch (RuntimeException | LinkageError e) {
			// Gone already.
		}
	}

	/**
	 * The card shows another item: its worker stops at its next frame and its still goes. The frames made stay kept for
	 * the session ({@link #cached}) until another set replaces them.
	 */
	void release() {
		dropFirst();
		generation++;
		pixels = null;
		shown = null;
		settle.clear();
		if (state != FAILED) {
			state = NONE;
		}
	}

	/** A card size asked for anew holds {@link #SETTLE_NANOS} before its frames are made again. Pure. */
	static final class Settle {
		private int w = -1;
		private int h = -1;
		private long since;

		/** Whether {@code w} x {@code h}, asked for at {@code now}, has been the size asked for long enough. */
		boolean due(int w, int h, long now) {
			if (w != this.w || h != this.h) {
				this.w = w;
				this.h = h;
				since = now;
				return false;
			}
			return now - since >= SETTLE_NANOS;
		}

		void clear() {
			w = -1;
			h = -1;
		}
	}
}

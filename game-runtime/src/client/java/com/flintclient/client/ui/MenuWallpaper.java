package com.flintclient.client.ui;

import com.flintclient.client.FlintLog;
import com.flintclient.client.platform.HudData;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Palette;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.jspecify.annotations.Nullable;

/**
 * This game's menu wallpaper: the picture the Flint app chose for this launch (a different one each launch, from its shuffle
 * of the bundled wallpapers), shown behind Flint's main menu, its pages and the windows opened from it, in place of Flint's
 * menu artwork ({@link Backdrop}). The app copies it to {@code config/flint/menu-wallpaper.jpg} and names it in the runtime's
 * config ({@code ui.wallpaper} in {@code flint-performance.json}); a launch without that name keeps the artwork. The bundled
 * pictures are pixel art at their own grid (640 × 360 blocks, lossless PNG).
 *
 * <p>It is read and decoded on a worker thread from Flint's start ({@link #start}, while Minecraft is still loading) and
 * uploaded on the render thread by the first frame that draws it, so the first main menu already shows it. The same picture
 * stays for the whole session. Drawn cover-fit (cropped evenly on the overflowing side, never stretched): a picture smaller than
 * the window is enlarged by the smallest whole factor that covers it, nearest-neighbour, so every block is k × k identical
 * pixels with hard edges (no blend, no seam); only a picture larger than the window is shrunk by area. Made once on the CPU at
 * the window's exact pixels and drawn texel for pixel (nearest sampling, no GPU filtering), with only a soft dark
 * vignette and a fall at the bottom for the text on it, the same in every theme (a light theme lightens panels, not the picture).
 * A file that is missing or can't be read leaves the artwork, silently. Platform-free (every line, 1.8.9 included).
 *
 * <p>An animated wallpaper adds its frames beside the still ({@code config/flint/menu-wallpaper-frames.png}: frames of the
 * still's size stacked top to bottom, at {@code ui.wallpaperFps}). They are decoded once on the same worker and packed into
 * one atlas texture (at most {@link #MAX_FRAMES} frames, {@link #MAX_ATLAS} square), drawn by the GPU at the same whole factor
 * and crop as the still, nearest-neighbour: nothing is made or uploaded per frame, so it can't drop frames or grow. Its
 * clock runs only while it is drawn (a world, a hidden or minimized window pause it where it is) and stands still under
 * reduced motion. Pixel art only; a low-end machine ({@link #lowEnd}), a broken or oversized strip, or a window smaller
 * than one frame keep the still.
 */
public final class MenuWallpaper {
	/** Where the app puts it, under the game's config folder. */
	static final String FILE = "flint/menu-wallpaper.png";
	private static final String CONFIG_FILE = "flint-performance.json";
	/** The largest size it is kept at (the bundled pictures' own); a larger picture is scaled down to fit. */
	static final int MAX_W = 2560;
	static final int MAX_H = 1440;
	/** The vignette's texture: a small radial ramp, stretched smoothly over the window. */
	private static final int VIGNETTE = 64;
	/** How long the first frame that wants it may wait for its decoding (it is normally long done by then). */
	private static final long FIRST_WAIT_MILLIS = 1000;
	/** Where the app puts an animated wallpaper's frames, under the game's config folder. */
	static final String FRAMES_FILE = "flint/menu-wallpaper-frames.png";
	/** The most frames kept (48: four seconds at 12 a second, looped). */
	static final int MAX_FRAMES = 48;
	/** The largest atlas the frames are packed into, each side (every GPU takes 4096). */
	static final int MAX_ATLAS = 4096;
	/** The fastest a wallpaper animates, frames a second. */
	static final int MAX_FPS = 30;
	/** A gap between two drawn frames longer than this was time the wallpaper wasn't in view: its clock doesn't run over it. */
	static final long PAUSE_NANOS = 250_000_000L;

	/** The decoded picture, its pixels ARGB, and an animated wallpaper's frames (null: a still one). */
	private record Decoded(int width, int height, int[] pixels, @Nullable Frames frames) {
	}

	/**
	 * An animated wallpaper's frames: {@code count} frames of {@code frameW × frameH}, frame i at column {@code i % cols} and
	 * row {@code i / cols} of an {@code atlasW × atlasH} atlas, at {@code fps}; {@code atlas} its pixels (in
	 * {@link Texture#WRITE_LAYOUT}) until uploaded, then null.
	 */
	record Frames(int frameW, int frameH, int count, int cols, int atlasW, int atlasH, int fps, int @Nullable [] atlas) {
	}

	private static @Nullable Path file;
	private static @Nullable CompletableFuture<@Nullable Decoded> decoding;
	private static @Nullable Decoded source;
	private static @Nullable Texture texture;
	/** The texture being made for a new window size (on a worker), and that size. */
	private static @Nullable CompletableFuture<Sized> resizing;
	private static int wantW;
	private static int wantH;
	private static int wantWinW;
	private static int wantWinH;
	private static int textureW;
	private static int textureH;
	private static int textureWinW;
	private static int textureWinH;
	private static @Nullable Texture vignette;
	/** No wallpaper this session (none named, or it couldn't be read): the artwork is drawn. */
	private static volatile boolean off;
	private static boolean waited;
	private static @Nullable Path framesFile;
	/** The frames a second the app named ({@code ui.wallpaperFps}); 0: a still wallpaper. */
	private static volatile int framesFps;
	/** The animated wallpaper's atlas once uploaded, and its layout (pixels dropped). */
	private static @Nullable Texture frames;
	private static @Nullable Frames framesLayout;
	/** Seconds the animation has been in view, and when it was last drawn ({@link System#nanoTime}; 0: not yet). */
	private static double clock;
	private static long lastDrawn;

	private MenuWallpaper() {
	}

	/** Starts reading this launch's wallpaper from {@code configDir} on a worker thread (Flint's start). Any thread. */
	public static synchronized void start(Path configDir) {
		if (file != null || off) {
			return;
		}
		file = configDir.resolve(FILE);
		framesFile = configDir.resolve(FRAMES_FILE);
		Path config = configDir.resolve(CONFIG_FILE);
		decode(config);
	}

	/** Reads it again after {@link #release} (a world was left), for the next menu frame. Any thread. */
	public static synchronized void preload() {
		if (texture == null && decoding == null && file != null && !off) {
			decode(null);
		}
	}

	/** Whether this session has a wallpaper (named for this launch and not found broken): the artwork isn't needed. */
	public static boolean active() {
		return file != null && !off;
	}

	private static void decode(@Nullable Path config) {
		Path source = file;
		Path framesSource = framesFile;
		CompletableFuture<@Nullable Decoded> future = new CompletableFuture<>();
		decoding = future;
		Thread worker = new Thread(() -> {
			Decoded decoded = null;
			try {
				String name = config == null ? "" : named(config);
				if (config != null) {
					framesFps = fps(config);
				}
				if (name != null) {
					decoded = source == null ? null : read(source);
					if (decoded == null) {
						FlintLog.LOGGER.info("Flint: the menu wallpaper couldn't be read; the menu artwork is shown");
					} else if (config != null) {
						FlintLog.LOGGER.info("Flint: menu wallpaper {} ({}x{})", name, decoded.width(), decoded.height());
					}
					int fps = framesFps;
					if (decoded != null && fps > 0 && framesSource != null) {
						Frames animated = readFrames(framesSource, decoded.width(), decoded.height(), fps, config != null);
						decoded = new Decoded(decoded.width(), decoded.height(), decoded.pixels(), animated);
					}
				}
			} catch (Exception | LinkageError e) {
				decoded = null;
			}
			if (decoded == null) {
				off = true;
			}
			future.complete(decoded);
		}, "Flint menu wallpaper");
		worker.setDaemon(true);
		worker.setPriority(com.flintclient.client.perf.ThreadPriority.BACKGROUND);
		worker.start();
	}

	/** The wallpaper the app named for this launch ({@code ui.wallpaper}), or null when it named none. */
	static @Nullable String named(Path config) {
		try {
			if (!Files.isRegularFile(config)) {
				return null;
			}
			JsonElement root = JsonParser.parseString(new String(Files.readAllBytes(config), StandardCharsets.UTF_8));
			if (!root.isJsonObject()) {
				return null;
			}
			JsonElement ui = root.getAsJsonObject().get("ui");
			if (ui == null || !ui.isJsonObject()) {
				return null;
			}
			JsonElement name = ((JsonObject) ui).get("wallpaper");
			return name != null && name.isJsonPrimitive() && !name.getAsString().isEmpty() ? name.getAsString() : null;
		} catch (java.io.IOException | RuntimeException e) {
			return null;
		}
	}

	/** The frames a second the app named for an animated wallpaper ({@code ui.wallpaperFps}, at most {@link #MAX_FPS}), or 0. */
	static int fps(Path config) {
		try {
			JsonElement root = JsonParser.parseString(new String(Files.readAllBytes(config), StandardCharsets.UTF_8));
			JsonElement ui = root.isJsonObject() ? root.getAsJsonObject().get("ui") : null;
			JsonElement fps = ui != null && ui.isJsonObject() ? ((JsonObject) ui).get("wallpaperFps") : null;
			return fps != null && fps.isJsonPrimitive() && fps.getAsJsonPrimitive().isNumber() ? Math.clamp(fps.getAsInt(), 0, MAX_FPS) : 0;
		} catch (java.io.IOException | RuntimeException e) {
			return 0;
		}
	}

	/** A machine an animation would cost too much on: two cores or fewer, or a game given under 1.5 GB. Pure. */
	static boolean lowEnd(int cores, long maxMemory) {
		return cores <= 2 || maxMemory < 1536L * 1024 * 1024;
	}

	/**
	 * An animated wallpaper's frames at {@code path} for a {@code pw × ph} still, packed into their atlas, or null (the still is
	 * shown) on a low-end machine, for a picture that isn't pixel art, or a strip that isn't whole frames of the still's size
	 * or has too many. {@code log}: say which, once a launch.
	 */
	private static @Nullable Frames readFrames(Path path, int pw, int ph, int fps, boolean log) throws java.io.IOException {
		if (!Files.isRegularFile(path)) {
			return null;
		}
		Runtime runtime = Runtime.getRuntime();
		String still = lowEnd(runtime.availableProcessors(), runtime.maxMemory()) ? "a low-end machine"
				: pw > PIXEL_ART_W ? "not pixel art" : null;
		Frames frames = null;
		if (still == null) {
			ImageIO.setUseCache(false);
			BufferedImage strip = ImageIO.read(path.toFile());
			frames = strip == null ? null : pack(strip, pw, ph, fps);
			still = frames == null ? "frames that don't fit" : null;
		}
		if (log) {
			if (frames != null) {
				FlintLog.LOGGER.info("Flint: animated menu wallpaper, {} frames at {} a second ({}x{} atlas)", frames.count(), fps, frames.atlasW(), frames.atlasH());
			} else {
				FlintLog.LOGGER.info("Flint: the menu wallpaper stays still ({})", still);
			}
		}
		if (frames != null) {
			int[] px = frames.atlas();
			for (int i = 0; px != null && i < px.length; i++) {
				px[i] = Texture.WRITE_LAYOUT.from(px[i]);
			}
		}
		return frames;
	}

	/**
	 * The atlas for {@code count} frames of {@code pw × ph}: {cols, rows, width, height}, as many frames across as fit
	 * {@link #MAX_ATLAS}; null when there are fewer than two frames, more than {@link #MAX_FRAMES}, or they don't fit. Pure.
	 */
	static int @Nullable [] atlasLayout(int pw, int ph, int count) {
		if (count < 2 || count > MAX_FRAMES || pw < 1 || ph < 1) {
			return null;
		}
		int cols = Math.min(count, MAX_ATLAS / pw);
		if (cols < 1) {
			return null;
		}
		int rows = (count + cols - 1) / cols;
		return rows * ph > MAX_ATLAS ? null : new int[] {cols, rows, cols * pw, rows * ph};
	}

	/** {@code strip}'s frames ({@code pw × ph} each, top to bottom) packed into their atlas, ARGB opaque; or null (see {@link #atlasLayout}). Pure; any thread. */
	static @Nullable Frames pack(BufferedImage strip, int pw, int ph, int fps) {
		if (strip.getWidth() != pw || strip.getHeight() % ph != 0) {
			return null;
		}
		int count = strip.getHeight() / ph;
		int[] layout = atlasLayout(pw, ph, count);
		if (layout == null) {
			return null;
		}
		int cols = layout[0];
		int atlasW = layout[2];
		int atlasH = layout[3];
		int[] atlas = new int[atlasW * atlasH];
		// Each frame's rows straight into its place in the atlas (no copy of the whole strip).
		for (int i = 0; i < count; i++) {
			strip.getRGB(0, i * ph, pw, ph, atlas, i / cols * ph * atlasW + i % cols * pw, atlasW);
		}
		for (int i = 0; i < atlas.length; i++) {
			atlas[i] |= 0xFF000000;
		}
		return new Frames(pw, ph, count, cols, atlasW, atlasH, Math.clamp(fps, 1, MAX_FPS), atlas);
	}

	/**
	 * Where a {@code pw × ph} frame is drawn to cover a {@code winW × winH} window, {x, y, width, height} in pixels: at the
	 * still's whole factor and centred crop ({@link #enlarge}), a pixel or two wider when the factor falls just short; null when
	 * the window is smaller than a frame (the still, resampled, is drawn then). Pure.
	 */
	static int @Nullable [] placement(int winW, int winH, int pw, int ph) {
		int k = wholeScale(winW, winH, pw, ph);
		if (k == 0) {
			return null;
		}
		int drawW = Math.max(k * pw, winW);
		int drawH = Math.max(k * ph, winH);
		return new int[] {-Math.floorDiv(drawW - winW, 2), -Math.floorDiv(drawH - winH, 2), drawW, drawH};
	}

	/**
	 * The animation's clock after a frame drawn at {@code now} (the last at {@code last}, 0 for none): on by the time between them,
	 * unless that gap was a pause ({@link #PAUSE_NANOS}: the wallpaper wasn't in view) or motion is reduced. Pure.
	 */
	static double advance(double clock, long last, long now, boolean reduced) {
		long gap = now - last;
		return reduced || last == 0 || gap <= 0 || gap > PAUSE_NANOS ? clock : clock + gap / 1.0e9;
	}

	/** The frame shown {@code seconds} into a {@code count}-frame loop at {@code fps}. Pure. */
	static int frameAt(double seconds, int fps, int count) {
		return (int) Math.floorMod((long) Math.floor(seconds * fps), (long) count);
	}

	/** The picture at {@code source} as decoded (ARGB, its own size, at most {@link #MAX_W} × {@link #MAX_H}), or null when it can't be read. */
	private static @Nullable Decoded read(Path source) throws java.io.IOException {
		if (!Files.isRegularFile(source)) {
			return null;
		}
		ImageIO.setUseCache(false);
		BufferedImage image = ImageIO.read(source.toFile());
		if (image == null || image.getWidth() < 16 || image.getHeight() < 16) {
			return null;
		}
		int w = image.getWidth();
		int h = image.getHeight();
		int[] argb = image.getRGB(0, 0, w, h, null, 0, w);
		if (w > MAX_W || h > MAX_H) {
			// A larger picture than Flint ships: brought to the largest size kept, by area (every source pixel counted once).
			float scale = Math.min(MAX_W / (float) w, MAX_H / (float) h);
			int sw = Math.max(1, Math.round(w * scale));
			int sh = Math.max(1, Math.round(h * scale));
			argb = resample(argb, w, h, 0, 0, w, h, sw, sh);
			w = sw;
			h = sh;
		}
		return new Decoded(w, h, argb, null);
	}

	/**
	 * The {@code u, v, cropW × cropH} part of a {@code w × h} ARGB picture at exactly {@code outW × outH} pixels: each axis that
	 * shrinks averages the source pixels each output pixel covers (a box filter with fractional edges: no aliasing and no extra
	 * softening), each axis that grows interpolates linearly between the two nearest. Opaque output. Pure; any thread.
	 */
	static int[] resample(int[] argb, int w, int h, float u, float v, float cropW, float cropH, int outW, int outH) {
		// Across first (every source row, only the rows the crop needs), then down.
		int rowFrom = Math.max(0, (int) Math.floor(v) - 1);
		int rowTo = Math.min(h, (int) Math.ceil(v + cropH) + 1);
		int rows = rowTo - rowFrom;
		int[] across = new int[rows * outW];
		Axis ax = new Axis(w, u, cropW, outW);
		for (int r = 0; r < rows; r++) {
			int base = (rowFrom + r) * w;
			for (int x = 0; x < outW; x++) {
				across[r * outW + x] = ax.sample(argb, base, 1, x);
			}
		}
		Axis ay = new Axis(rows, v - rowFrom, cropH, outH);
		int[] out = new int[outW * outH];
		for (int x = 0; x < outW; x++) {
			for (int y = 0; y < outH; y++) {
				out[y * outW + x] = ay.sample(across, x, outW, y);
			}
		}
		return out;
	}

	/** One axis of {@link #resample}: output pixel {@code i}'s source span and weights. */
	private static final class Axis {
		private final int size;
		private final float from;
		private final float step;
		private final boolean shrinks;

		Axis(int size, float from, float length, int out) {
			this.size = size;
			this.from = from;
			this.step = length / out;
			this.shrinks = step > 1.0F;
		}

		int sample(int[] px, int base, int stride, int i) {
			float r = 0;
			float g = 0;
			float b = 0;
			if (shrinks) {
				float a0 = from + i * step;
				float a1 = a0 + step;
				int s0 = Math.max(0, (int) Math.floor(a0));
				int s1 = Math.min(size, (int) Math.ceil(a1));
				float total = 0;
				for (int s = s0; s < s1; s++) {
					float weight = Math.min(a1, s + 1) - Math.max(a0, s);
					if (weight <= 0) {
						continue;
					}
					int c = px[base + s * stride];
					r += (c >> 16 & 0xFF) * weight;
					g += (c >> 8 & 0xFF) * weight;
					b += (c & 0xFF) * weight;
					total += weight;
				}
				if (total <= 0) {
					return px[base + Math.clamp(s0, 0, size - 1) * stride] | 0xFF000000;
				}
				r /= total;
				g /= total;
				b /= total;
			} else {
				float at = from + (i + 0.5F) * step - 0.5F;
				int s0 = (int) Math.floor(at);
				float t = at - s0;
				int c0 = px[base + Math.clamp(s0, 0, size - 1) * stride];
				int c1 = px[base + Math.clamp(s0 + 1, 0, size - 1) * stride];
				r = (c0 >> 16 & 0xFF) * (1 - t) + (c1 >> 16 & 0xFF) * t;
				g = (c0 >> 8 & 0xFF) * (1 - t) + (c1 >> 8 & 0xFF) * t;
				b = (c0 & 0xFF) * (1 - t) + (c1 & 0xFF) * t;
			}
			return 0xFF000000 | Math.round(r) << 16 | Math.round(g) << 8 | Math.round(b);
		}
	}

	/** The decoded picture once its decoding is done (waiting the first time, for the first menu frame), else null. Render thread. */
	private static @Nullable Decoded source() {
		if (source != null || off) {
			return source;
		}
		CompletableFuture<@Nullable Decoded> pending = decoding;
		if (pending == null) {
			return null;
		}
		Decoded decoded;
		try {
			if (!pending.isDone() && !waited) {
				// The first menu frame: wait for it rather than show the artwork and swap.
				waited = true;
				pending.get(FIRST_WAIT_MILLIS, TimeUnit.MILLISECONDS);
			}
			if (!pending.isDone()) {
				return null;
			}
			decoded = pending.getNow(null);
		} catch (Exception e) {
			decoded = null;
		}
		decoding = null;
		if (decoded == null) {
			off = true;
			return null;
		}
		source = decoded;
		return decoded;
	}

	/**
	 * The texture for a {@code w × h} pixel area (the {@code winW × winH} window and the pixels past its right and bottom edges): the
	 * picture cover-cropped and scaled on the CPU ({@link #sized}) to exactly that size, so the
	 * frame draws it texel for pixel (no GPU filtering: the old way, a 2560 × 1440 texture stretched 0.2 % to the screen's size
	 * plus a unit and sampled linearly, blended every pixel with its neighbour). The first size is made here (the first frame
	 * waits for it); a new window size is made on a worker, the previous texture stretched until it's ready. Render thread.
	 */
	private static @Nullable Texture texture(int w, int h, int winW, int winH) {
		Decoded picture = source();
		if (picture == null) {
			return null;
		}
		CompletableFuture<Sized> made = resizing;
		if (made != null && made.isDone()) {
			resizing = null;
			if (!made.isCompletedExceptionally()) {
				upload(made.join());
			}
		}
		if (texture == null || textureW != w || textureH != h || textureWinW != winW || textureWinH != winH) {
			if (texture == null) {
				upload(sized(picture, w, h, winW, winH));
			} else if (resizing == null || wantW != w || wantH != h || wantWinW != winW || wantWinH != winH) {
				wantW = w;
				wantH = h;
				wantWinW = winW;
				wantWinH = winH;
				CompletableFuture<Sized> next = new CompletableFuture<>();
				resizing = next;
				Thread worker = new Thread(() -> {
					try {
						next.complete(sized(picture, w, h, winW, winH));
					} catch (RuntimeException | Error e) {
						next.completeExceptionally(e);
					}
				}, "Flint menu wallpaper size");
				worker.setDaemon(true);
				worker.start();
			}
		}
		return texture;
	}

	/** The picture made for one window size. */
	private record Sized(int width, int height, int winW, int winH, int[] pixels) {
	}

	/**
	 * The picture for a {@code w × h} area that holds the {@code winW × winH} window at its top left (a screen is a whole number
	 * of GUI units, the area drawn one unit more): the window is what is covered and centred on. A picture no larger than that is enlarged by the smallest whole factor that covers it
	 * ({@link #wholeScale}), nearest-neighbour ({@link #enlarge}); a larger one is shrunk by area ({@link #resample}). Pure; any thread.
	 */
	static int[] scaled(int[] argb, int pw, int ph, int w, int h, int winW, int winH) {
		winW = Math.clamp(winW, 1, w);
		winH = Math.clamp(winH, 1, h);
		// Pixel art (a grid of at most PIXEL_ART_W blocks across) is enlarged by whole factors; a full-resolution picture is resampled.
		int k = pw <= PIXEL_ART_W ? wholeScale(winW, winH, pw, ph) : 0;
		if (k > 0) {
			return enlarge(argb, pw, ph, k, winW, winH, w, h);
		}
		float[] crop = cover(winW, winH, pw, ph, new float[4]);
		float perPx = crop[2] / winW;
		return resample(argb, pw, ph, crop[0], crop[1], w * perPx, h * perPx, w, h);
	}

	/** The most a whole-factor picture may fall short of the window per axis (its edge blocks then a pixel wider): no jump to the next factor for a stray pixel. */
	static final int SHORT = 2;

	/** The widest picture treated as pixel art (enlarged by whole factors, nearest-neighbour); a wider one is resampled smoothly. */
	static final int PIXEL_ART_W = 1280;

	/**
	 * The smallest whole factor {@code k} at which a {@code pw × ph} picture covers a {@code winW × winH} window (within {@link #SHORT}
	 * pixels), or 0 when the picture is larger than the window (no enlargement: it is shrunk). Pure.
	 */
	static int wholeScale(int winW, int winH, int pw, int ph) {
		if (pw > winW + SHORT || ph > winH + SHORT) {
			return 0;
		}
		int k = 1;
		while (k * pw + SHORT < winW || k * ph + SHORT < winH) {
			k++;
		}
		return k;
	}

	/**
	 * The {@code pw × ph} picture at {@code k} times its size, nearest-neighbour (each source pixel a {@code k × k} square of its
	 * exact colour), cropped evenly to the {@code winW × winH} window and written into a {@code w × h} area (the window plus the
	 * pixels past its edges, which repeat the edge blocks). Pure; any thread.
	 */
	static int[] enlarge(int[] argb, int pw, int ph, int k, int winW, int winH, int w, int h) {
		int offX = Math.floorDiv(k * pw - winW, 2);
		int offY = Math.floorDiv(k * ph - winH, 2);
		int[] columns = new int[w];
		for (int x = 0; x < w; x++) {
			columns[x] = Math.clamp(Math.floorDiv(x + offX, k), 0, pw - 1);
		}
		int[] out = new int[w * h];
		for (int y = 0; y < h; y++) {
			int row = Math.clamp(Math.floorDiv(y + offY, k), 0, ph - 1) * pw;
			int base = y * w;
			for (int x = 0; x < w; x++) {
				out[base + x] = argb[row + columns[x]] | 0xFF000000;
			}
		}
		return out;
	}

	private static Sized sized(Decoded picture, int w, int h, int winW, int winH) {
		int[] px = scaled(picture.pixels(), picture.width(), picture.height(), w, h, winW, winH);
		for (int i = 0; i < px.length; i++) {
			px[i] = Texture.WRITE_LAYOUT.from(px[i]);
		}
		return new Sized(w, h, winW, winH, px);
	}

	private static void upload(Sized sized) {
		// Nearest sampling: drawn texel for pixel, every block edge stays a hard pixel edge.
		texture = Texture.uploadFixed("menu_wallpaper", sized.width(), sized.height(), sized.pixels(), false);
		textureW = sized.width();
		textureH = sized.height();
		textureWinW = sized.winW();
		textureWinH = sized.winH();
	}

	/** Frees its textures and the decoded picture (a world was joined); {@link #preload} reads the same picture again. Render thread. */
	public static void release() {
		Texture t = texture;
		Texture f = frames;
		texture = null;
		frames = null;
		framesLayout = null;
		lastDrawn = 0;
		source = null;
		resizing = null;
		waited = false;
		if (t != null) {
			t.release();
		}
		if (f != null) {
			f.release();
		}
	}

	/**
	 * The animated wallpaper's atlas, uploaded by the first frame that wants it (the packed pixels are then dropped), or null
	 * for a still wallpaper. Render thread.
	 */
	private static @Nullable Texture frames() {
		Decoded picture = source();
		if (frames == null && picture != null && picture.frames() != null) {
			Frames packed = picture.frames();
			int[] px = packed.atlas();
			if (px != null) {
				// Nearest sampling, as the still: every block edge a hard pixel edge.
				frames = Texture.uploadFixed("menu_wallpaper_frames", packed.atlasW(), packed.atlasH(), px, false);
				framesLayout = new Frames(packed.frameW(), packed.frameH(), packed.count(), packed.cols(), packed.atlasW(), packed.atlasH(), packed.fps(), null);
			}
			source = new Decoded(picture.width(), picture.height(), picture.pixels(), null);
		}
		return frames;
	}

	/** Draws the animation's frame for now over the {@code winW × winH} window; false when there is none to draw (the still is drawn). */
	private static boolean paintFrames(Canvas c, int winW, int winH) {
		Texture atlas = frames();
		Frames f = framesLayout;
		int[] at = atlas == null || f == null ? null : placement(winW, winH, f.frameW(), f.frameH());
		if (at == null || f == null || atlas == null) {
			return false;
		}
		long now = System.nanoTime();
		clock = advance(clock, lastDrawn, now, Motion.reduced());
		lastDrawn = now;
		int i = frameAt(clock, f.fps(), f.count());
		c.frame().blit(atlas, at[0], at[1], i % f.cols() * f.frameW(), i / f.cols() * f.frameH(), at[2], at[3], f.frameW(), f.frameH(), f.atlasW(), f.atlasH(), c.tint(0xFFFFFFFF));
		return true;
	}

	/**
	 * Draws the wallpaper over the {@code w × h} pixels at the top left, texel for pixel, under a dark veil at {@code veil} (0 on
	 * the main menu: the picture as it is) and a soft dark vignette that keeps the text drawn on it readable; false (nothing
	 * drawn) when there is none. The same in every theme: a light theme lightens its panels, never the picture.
	 */
	static boolean paint(Canvas c, int w, int h, float veil) {
		return paint(c, w, h, veil, shade());
	}

	/** {@link #paint(Canvas, int, int, float)} with the veil in {@code veilColour} (a light theme's cream on a page whose text is drawn straight on it). */
	static boolean paint(Canvas c, int w, int h, float veil, int veilColour) {
		// The area runs a GUI unit past the window's right and bottom edges (Backdrop): the picture is centred on the window itself.
		if (!active()) {
			return false;
		}
		int winW = HudData.windowWidth();
		int winH = HudData.windowHeight();
		if (!paintFrames(c, winW, winH)) {
			Texture picture = texture(w, h, winW, winH);
			if (picture == null) {
				return false;
			}
			if (textureW == w && textureH == h) {
				c.frame().blit(picture, 0, 0, 0, 0, w, h, w, h, w, h, c.tint(0xFFFFFFFF));
			} else {
				// A new window size is being made: the previous one, stretched, for those few frames.
				c.frame().blit(picture, 0, 0, 0, 0, w, h, textureW, textureH, textureW, textureH, c.tint(0xFFFFFFFF));
			}
		}
		int shade = shade();
		if (veil > 0) {
			c.fill(0, 0, w, h, Palette.withAlpha(veilColour, veil));
		}
		Texture edge = vignette();
		c.frame().blit(edge, 0, 0, 0, 0, w, h, VIGNETTE, VIGNETTE, VIGNETTE, VIGNETTE, c.tint(Palette.withAlpha(shade, VIGNETTE_ALPHA)));
		// A soft fall at the bottom, under the version line.
		c.gradient(0, h * 3 / 4, w, h, 0x00000000, Palette.withAlpha(shade, 0.35F));
		return true;
	}

	/** How dark the vignette's corners get. */
	static final float VIGNETTE_ALPHA = 0.5F;

	/** The colour the picture is shaded towards: a dark theme's background, or near black under a light theme (never its cream). */
	static int shade() {
		return Palette.light() ? 0xFF08080A : Palette.BACKGROUND_TOP;
	}

	/**
	 * The part of a {@code texW × texH} picture shown in a {@code w × h} window, as {u, v, width, height} in its pixels: the
	 * larger scale factor fills the window and the other axis is cropped evenly. Pure.
	 */
	static float[] cover(int w, int h, int texW, int texH, float[] into) {
		float scale = Math.max(w / (float) texW, h / (float) texH);
		float visibleW = Math.min(texW, w / scale);
		float visibleH = Math.min(texH, h / scale);
		into[0] = (texW - visibleW) / 2.0F;
		into[1] = (texH - visibleH) / 2.0F;
		into[2] = visibleW;
		into[3] = visibleH;
		return into;
	}

	/** The vignette's texture (white, its alpha rising smoothly towards the edges and most in the corners). Render thread. */
	private static Texture vignette() {
		Texture t = vignette;
		if (t == null) {
			t = Texture.upload("menu_vignette", VIGNETTE, VIGNETTE, vignettePixels(VIGNETTE), true);
			vignette = t;
		}
		return t;
	}

	/** The vignette's ARGB pixels at {@code size × size}. Pure. */
	static int[] vignettePixels(int size) {
		int[] argb = new int[size * size];
		float half = (size - 1) / 2.0F;
		for (int y = 0; y < size; y++) {
			for (int x = 0; x < size; x++) {
				float dx = (x - half) / half;
				float dy = (y - half) / half;
				float d = (float) Math.sqrt(dx * dx + dy * dy) / (float) Math.sqrt(2.0);
				float t = Math.max(0.0F, Math.min(1.0F, (d - 0.3F) / 0.7F));
				float a = t * t * (3.0F - 2.0F * t);
				argb[y * size + x] = Math.round(a * 255.0F) << 24 | 0xFFFFFF;
			}
		}
		return argb;
	}
}

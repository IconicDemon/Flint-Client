package com.flintclient.client.ui.widget;

import com.flintclient.client.platform.Images;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Pixels;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * The player's latest screenshot as a small picture (the pause menu's Screenshots item, owner 12-20 v2b): the newest PNG in the
 * game's {@code screenshots} folder, read and shrunk off the render thread the first time it is asked for (and again when a newer
 * one is taken), uploaded once on the render thread. Null until it is ready, or when there are none.
 */
public final class LastScreenshot {
	/** The picture's size in pixels: 44 × 26 units at up to 3 pixels a unit. */
	public static final int W = 132;
	public static final int H = 78;

	private static final AtomicReference<@Nullable Pixels> READY = new AtomicReference<>();
	private static volatile boolean reading;
	private static @Nullable Texture texture;
	private static @Nullable Path shown;
	private static long checkedAt;

	private LastScreenshot() {
	}

	/** The latest screenshot's picture ({@link #W} × {@link #H}), or null (none yet, or still being read). Render thread. */
	public static @Nullable Texture texture() {
		Pixels pixels = READY.getAndSet(null);
		if (pixels != null) {
			if (texture != null) {
				texture.release();
			}
			texture = Texture.upload("pause/last_screenshot", pixels.width(), pixels.height(), pixels.argb(), true);
		}
		long now = System.currentTimeMillis();
		if (!reading && now - checkedAt > 5_000) {
			checkedAt = now;
			reading = true;
			Thread worker = new Thread(LastScreenshot::read, "Flint last screenshot");
			worker.setDaemon(true);
			worker.setPriority(Thread.MIN_PRIORITY);
			worker.start();
		}
		return texture;
	}

	private static void read() {
		try {
			Path folder = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("screenshots");
			if (!Files.isDirectory(folder)) {
				return;
			}
			Path newest = null;
			long newestAt = Long.MIN_VALUE;
			try (Stream<Path> files = Files.list(folder)) {
				for (Path file : (Iterable<Path>) files::iterator) {
					String name = file.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
					if (!name.endsWith(".png")) {
						continue;
					}
					long at = Files.getLastModifiedTime(file).toMillis();
					if (at > newestAt) {
						newestAt = at;
						newest = file;
					}
				}
			}
			if (newest == null || newest.equals(shown)) {
				return;
			}
			Pixels picture = Images.decode(Files.readAllBytes(newest));
			if (picture == null || picture.width() <= 0 || picture.height() <= 0) {
				return;
			}
			shown = newest;
			READY.set(shrink(picture));
		} catch (Exception | LinkageError e) {
			// No picture: the item shows its words alone.
		} finally {
			reading = false;
		}
	}

	/** The picture cropped to {@link #W}:{@link #H} about its middle and averaged down to that size. */
	static Pixels shrink(Pixels in) {
		int sw = in.width();
		int sh = in.height();
		float want = W / (float) H;
		int cw = sw;
		int ch = Math.round(sw / want);
		if (ch > sh) {
			ch = sh;
			cw = Math.round(sh * want);
		}
		int ox = (sw - cw) / 2;
		int oy = (sh - ch) / 2;
		int[] src = in.argb();
		int[] out = new int[W * H];
		for (int y = 0; y < H; y++) {
			int y0 = oy + y * ch / H;
			int y1 = Math.max(y0 + 1, oy + (y + 1) * ch / H);
			for (int x = 0; x < W; x++) {
				int x0 = ox + x * cw / W;
				int x1 = Math.max(x0 + 1, ox + (x + 1) * cw / W);
				long r = 0;
				long g = 0;
				long b = 0;
				int n = 0;
				for (int yy = y0; yy < y1; yy++) {
					int row = yy * sw;
					for (int xx = x0; xx < x1; xx++) {
						int p = src[row + xx];
						r += p >> 16 & 255;
						g += p >> 8 & 255;
						b += p & 255;
						n++;
					}
				}
				out[y * W + x] = 0xFF000000 | (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
			}
		}
		return new Pixels(W, H, out);
	}
}

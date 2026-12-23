package com.flintclient.client.backdrop;

import com.flintclient.client.FlintLog;
import org.jspecify.annotations.Nullable;

/**
 * A small copy of the title's view kept through a world, so the first title frame after leaving it already shows the place:
 * when a world is joined (Live's pictures are let go), the title's still is read from disk on a low-priority thread and kept
 * in system memory at most {@link #MAX_W} wide (under 1 MB; nothing on the GPU while playing). Back at the title it is
 * uploaded for the very first frame, then the sharp still crossfades in over it (the usual 250 ms swap). Holder and shrink
 * are pure; the read runs on its own thread.
 */
final class LiveThumb {
	/** The widest copy kept (640 × 360 at 16:9: 0.9 MB in memory, the same on the GPU while it shows). */
	static final int MAX_W = 640;

	/** A copy {@code w × h}, ARGB. */
	record Picture(int w, int h, int[] px) {
	}

	private static volatile @Nullable Picture kept;
	private static volatile int generation;

	private LiveThumb() {
	}

	/** A world was joined with Live's title {@code w × h}: its still is read from disk and kept small (none kept: nothing). */
	static void keep(LiveEngine e, int w, int h) {
		if (w <= 0 || h <= 0) {
			return;
		}
		int mine = ++generation;
		Thread t = new Thread(() -> {
			try {
				int @Nullable [] argb = e.titleFromDisk(w, h);
				if (argb != null && generation == mine) {
					kept = shrink(argb, w, h, MAX_W);
				}
			} catch (RuntimeException | LinkageError ex) {
				FlintLog.LOGGER.debug("Flint: the live title copy for after a world couldn't be read", ex);
			}
		}, "Flint live title copy");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		t.start();
	}

	/** The kept copy, once (null: none). Render thread. */
	static @Nullable Picture take() {
		Picture p = kept;
		kept = null;
		return p;
	}

	/** Drops the copy (Live is no longer the pick). */
	static void forget() {
		generation++;
		kept = null;
	}

	/**
	 * {@code px} ({@code w × h}) shrunk by a whole factor to at most {@code maxW} wide: each output pixel the mean of its box,
	 * byte by byte (so any byte order of a pixel is kept as it is). Pure.
	 */
	static Picture shrink(int[] px, int w, int h, int maxW) {
		int k = Math.max(1, (w + maxW - 1) / maxW);
		int ow = Math.max(1, w / k);
		int oh = Math.max(1, h / k);
		int[] out = new int[ow * oh];
		int n = k * k;
		for (int y = 0; y < oh; y++) {
			for (int x = 0; x < ow; x++) {
				long b0 = 0;
				long b1 = 0;
				long b2 = 0;
				long b3 = 0;
				for (int dy = 0; dy < k; dy++) {
					int row = (y * k + dy) * w + x * k;
					for (int dx = 0; dx < k; dx++) {
						int p = px[row + dx];
						b0 += p & 0xFF;
						b1 += p >>> 8 & 0xFF;
						b2 += p >>> 16 & 0xFF;
						b3 += p >>> 24 & 0xFF;
					}
				}
				out[y * ow + x] = (int) ((b3 + n / 2) / n) << 24 | (int) ((b2 + n / 2) / n) << 16 | (int) ((b1 + n / 2) / n) << 8
					| (int) ((b0 + n / 2) / n);
			}
		}
		return new Picture(ow, oh, out);
	}
}

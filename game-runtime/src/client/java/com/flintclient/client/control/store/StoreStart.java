package com.flintclient.client.control.store;

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * The first Store cosmetics set-up's slow part, made once on a daemon worker instead of in the render thread's first
 * tick: the launcher's handoff read ({@link StoreHandoff}), the asset cache opened ({@link AssetCache}), and the game's
 * HTTP client ({@link GameHttp}). The capes service itself (and everything that touches render-thread state) is still
 * made on the render thread, once these are ready; until then its tick returns at once. Every line, 1.8.9 included.
 */
public final class StoreStart {
	/** What the worker made. */
	public record Parts(StoreHandoff handoff, AssetCache files) {
	}

	private static volatile @Nullable CompletableFuture<Parts> first;

	private StoreStart() {
	}

	/**
	 * The parts, or null while the worker still makes them (the first call starts it). A failure is thrown here, on the
	 * render thread, as it was when this work ran there (the caller's tick turns Store capes off for the session then).
	 */
	public static @Nullable Parts first(Path gameDir, Path profileCache) {
		return poll(() -> {
			GameHttp.client();
			StoreHandoff h = new StoreHandoff(gameDir);
			h.poll();
			return new Parts(h, AssetCache.forGame(h.assetCacheDir(), profileCache));
		});
	}

	static @Nullable Parts poll(Supplier<Parts> work) {
		CompletableFuture<Parts> f = first;
		if (f == null) {
			synchronized (StoreStart.class) {
				f = first;
				if (f == null) {
					f = CompletableFuture.supplyAsync(work, StoreStart::worker);
					first = f;
				}
			}
		}
		return f.isDone() ? f.join() : null;
	}

	/** Forgets the parts (tests). */
	static void resetForTest() {
		first = null;
	}

	private static void worker(Runnable task) {
		Thread t = new Thread(task, "Flint Store set-up");
		t.setDaemon(true);
		t.setPriority(Thread.NORM_PRIORITY - 1);
		t.start();
	}
}

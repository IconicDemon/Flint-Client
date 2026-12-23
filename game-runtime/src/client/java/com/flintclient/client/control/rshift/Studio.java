package com.flintclient.client.control.rshift;

import com.flintclient.client.control.feature.CapePng;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.ds.DsTheme;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.jspecify.annotations.Nullable;

/**
 * The stage every player and product render stands on (Store cards, the hero, the item viewer, try-on, wardrobe tiles): one
 * flat neutral surface in the theme's colours and a plain dark contact shadow under each render (owner, 12-20: no glow,
 * halo, wash or pattern). The shadow is one small pre-baked sprite tinted as it is drawn: nothing allocated a frame. Also
 * keeps the still renders ({@link StudioRender}) made on its worker and uploaded a few a frame, and the mannequin the Store
 * dresses.
 */
final class Studio {
	private Studio() {
	}

	// ---------- sprites ----------

	private static @Nullable Texture soft;
	private static final int SOFT = 64;

	/** A soft round spot: 1 at the middle, 0.42 at 62.5% out, nothing at the edge (the contact shadow's shape). */
	private static Texture soft() {
		Texture t = soft;
		if (t == null) {
			int[] px = new int[SOFT * SOFT];
			for (int y = 0; y < SOFT; y++) {
				for (int x = 0; x < SOFT; x++) {
					float dx = (x + 0.5F) / SOFT * 2 - 1;
					float dy = (y + 0.5F) / SOFT * 2 - 1;
					float r = (float) Math.sqrt(dx * dx + dy * dy);
					float a = r <= 0.625F ? 1 - (1 - 0.42F) * smooth(r / 0.625F) : r >= 1 ? 0 : 0.42F * (1 - smooth((r - 0.625F) / 0.375F));
					px[y * SOFT + x] = Math.round(Math.max(0, Math.min(1, a)) * 255) << 24 | 0xFFFFFF;
				}
			}
			t = Texture.upload("studio/soft", SOFT, SOFT, px, true);
			soft = t;
		}
		return t;
	}

	private static float smooth(float t) {
		float k = Math.max(0, Math.min(1, t));
		return k * k * (3 - 2 * k);
	}

	// ---------- the stage ----------

	/**
	 * A stage in the pixel box ({@code x0}, {@code y0}) to ({@code x1}, {@code y1}), {@code r} its corner radius: one flat neutral
	 * surface (owner, 12-20: no glow, halo, wash or pattern anywhere; the render and its plain contact shadow do the rest).
	 */
	static void stage(Canvas c, int x0, int y0, int x1, int y1, int r) {
		stage(c, x0, y0, x1, y1, r, false);
	}

	/** {@link #stage}; {@code squareBottom}: only the top corners are round (a card's stage over its words). */
	static void stage(Canvas c, int x0, int y0, int x1, int y1, int r, boolean squareBottom) {
		int w = x1 - x0;
		int h = y1 - y0;
		if (w <= 0 || h <= 0) {
			return;
		}
		int fill = DsTheme.SURFACE_2 | 0xFF000000;
		if (squareBottom) {
			c.pushClip(x0, y0, x1, y1);
			c.roundRect(x0, y0, w, h + r, r, fill);
			c.popClip();
		} else {
			c.roundRect(x0, y0, w, h, r, fill);
		}
	}

	/** A soft oval of {@code argb} centred at ({@code cx}, {@code cy}) with radii {@code rx} by {@code ry} (pixels). */
	static void spot(Canvas c, float cx, float cy, float rx, float ry, int argb) {
		if ((argb >>> 24) == 0 || rx <= 0 || ry <= 0) {
			return;
		}
		c.texture(soft(), Math.round(cx - rx), Math.round(cy - ry), Math.max(1, Math.round(2 * rx)), Math.max(1, Math.round(2 * ry)), SOFT, SOFT, argb);
	}

	/** The plain dark contact shadow under a render {@code width} wide whose feet are at ({@code cx}, {@code feetY}) (pixels). */
	static void contact(Canvas c, float cx, float feetY, float width) {
		float h = width * 0.16F;
		// The sprite's 0.42 at 62.5% is the spec's 0.28 of 0.55 at 45%: the box is the ellipse's 72% stop.
		boolean light = DsTheme.light();
		spot(c, cx, feetY, width / 2, h / 2, light ? 0x4D462D1E : 0x8C000000);
	}

	// ---------- the mannequin ----------

	private static int @Nullable [] mannequin;
	private static @Nullable Texture mannequinTexture;
	private static boolean mannequinRead;

	/** The studio mannequin's 64 × 64 skin (the Store's model: our own, neutral), or null where the jar lacks it. */
	static int @Nullable [] mannequin() {
		if (!mannequinRead) {
			mannequinRead = true;
			try (java.io.InputStream in = Studio.class.getResourceAsStream("/assets/flintclient/textures/gui/studio_mannequin.png")) {
				if (in != null) {
					CapePng.Image image = CapePng.decode(in.readAllBytes(), 64, 64);
					if (image.width() == 64 && image.height() == 64) {
						mannequin = image.argb();
					}
				}
			} catch (java.io.IOException | CapePng.Refused | RuntimeException e) {
				mannequin = null;
			}
		}
		return mannequin;
	}

	/**
	 * Who wears the Store's still renders: the account's own skin ({@link AccountSkin}); while it is on its way, none (the
	 * picture waits); where the account has none, the mannequin.
	 */
	static int @Nullable [] wearer() {
		int[] own = AccountSkin.pixels();
		if (own != null) {
			return own;
		}
		return AccountSkin.waiting() ? null : mannequin();
	}

	/** The mannequin as a texture, for the live player on the Store's item page. */
	static @Nullable Texture mannequinTexture() {
		Texture t = mannequinTexture;
		int[] px = mannequin();
		if (t == null && px != null) {
			t = Texture.upload("studio/mannequin", 64, 64, px, false);
			mannequinTexture = t;
		}
		return t;
	}

	// ---------- still renders ----------

	private static final ExecutorService WORKER = Executors.newFixedThreadPool(2, task -> {
		Thread thread = new Thread(task, "Flint studio renders");
		thread.setDaemon(true);
		thread.setPriority(Thread.NORM_PRIORITY - 1);
		return thread;
	});

	/** A finished render, or a failed one ({@code pixels} null: asked again after a backoff). */
	private record Done(String key, int @Nullable [] pixels, int width, int height) {
	}

	private static final ConcurrentLinkedQueue<Done> DONE = new ConcurrentLinkedQueue<>();
	private static final Map<String, Texture> SHOTS = new LinkedHashMap<>(64, 0.75F, true);
	private static final java.util.Set<String> ASKED = new java.util.HashSet<>();
	private static final int MAX_SHOTS = 96;
	/** At most this many renders asked and not yet up (a window being resized asks for every size it passes): the rest wait. */
	private static final int MAX_WAITING = 2 * MAX_SHOTS;
	/** Failed renders: when each may be asked again (ms, {@link System#currentTimeMillis}) and how many times it failed. */
	private static final Map<String, long[]> FAILED = new LinkedHashMap<>(16, 0.75F, true);
	private static final int MAX_FAILED = 4 * MAX_SHOTS;
	private static int serial;

	/**
	 * The still render for {@code key} ({@code width × height} pixels), or null while it is made: {@code make} runs on the
	 * studio's worker the first time it is asked for. Render thread.
	 */
	static @Nullable Texture shot(String key, int width, int height, java.util.function.Supplier<int @Nullable []> make) {
		Texture t = SHOTS.get(key);
		if (t != null || ASKED.contains(key) || width <= 0 || height <= 0 || ASKED.size() - SHOTS.size() >= MAX_WAITING) {
			return t;
		}
		long[] failed = FAILED.get(key);
		if (failed != null && System.currentTimeMillis() < failed[0]) {
			return null;
		}
		ASKED.add(key);
		WORKER.execute(() -> {
			int[] px;
			try {
				px = make.get();
			} catch (RuntimeException | LinkageError e) {
				px = null;
			}
			// A failed render is reported too, so it is asked again later instead of staying blank for the session.
			DONE.add(new Done(key, px != null && px.length == width * height ? px : null, width, height));
		});
		return null;
	}

	/** The render for {@code key} when it is up, else null (nothing asked). */
	static @Nullable Texture get(String key) {
		return SHOTS.get(key);
	}

	/** Whether the render for {@code key} was asked for (made, being made, or failed). */
	static boolean asked(String key) {
		return ASKED.contains(key);
	}

	/** Whether the render for {@code key} is up. */
	static boolean ready(String key) {
		return SHOTS.containsKey(key);
	}

	/** Uploads the renders the worker finished (a few a frame, so a page of cards never hitches). Render thread, each frame. */
	static void pump() {
		for (int i = 0; i < 4; i++) {
			Done d = DONE.poll();
			if (d == null) {
				return;
			}
			if (d.pixels == null) {
				// Failed: asked again after 1 s, 2 s, 4 s... (at most a minute apart); the list of failures is bounded.
				ASKED.remove(d.key);
				long[] f = FAILED.get(d.key);
				int times = f == null ? 1 : (int) f[1] + 1;
				FAILED.put(d.key, new long[] {System.currentTimeMillis() + Math.min(60_000L, 1000L << Math.min(6, times - 1)), times});
				while (FAILED.size() > MAX_FAILED) {
					FAILED.remove(FAILED.keySet().iterator().next());
				}
				continue;
			}
			FAILED.remove(d.key);
			Texture t = Texture.upload("studio/shot/" + (serial++), d.width, d.height, d.pixels, false);
			Texture old = SHOTS.put(d.key, t);
			if (old != null) {
				old.release();
			}
			while (SHOTS.size() > MAX_SHOTS) {
				Map.Entry<String, Texture> eldest = SHOTS.entrySet().iterator().next();
				eldest.getValue().release();
				SHOTS.remove(eldest.getKey());
				ASKED.remove(eldest.getKey());
			}
		}
	}
}

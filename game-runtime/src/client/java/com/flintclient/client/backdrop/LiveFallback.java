package com.flintclient.client.backdrop;

import com.flintclient.client.FlintLog;
import com.flintclient.client.backdrop.live.GamePanorama;
import com.flintclient.client.backdrop.live.LivePano;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import org.jspecify.annotations.Nullable;

/**
 * What the title shows when Flint Live has nothing ready yet and nothing kept on disk (a first launch on a slow machine, the
 * scene still being built): the game's own title panorama, turning as the game's own does, under Live's veil and soft falls,
 * never an empty title. Its six pictures are the running game's own, read at run time (the launcher's asset store, else the
 * game jar): nothing of Minecraft's is shipped in Flint. Decoded and laid out as the turning view's four faces on a thread of
 * its own from Flint's start ({@link GamePanorama}), put on the GPU when first drawn (all four on the menu's first frame, else
 * one a frame: {@link #uploadsNow}; about 4.5 MB a face at most), drawn with the turning view's own mesh; Live fades in over
 * it once its first picture is ready, and then it is let go. Platform-free (every line).
 */
final class LiveFallback {
	/** It fades in over the flat backdrop when it comes after the first frame (a decode slower than the game's start). */
	private static final long FADE = 250_000_000L;
	private static final String PICTURES = "minecraft/textures/gui/title/background/panorama_";

	/** The faces being made (null: not asked, or taken), in the write layout. */
	private static volatile @Nullable Faces made;
	/** The faces taken and being put on the GPU, one a frame (null: none, or all up). Render thread. */
	private static @Nullable Faces uploading;
	private static volatile boolean asked;
	/** Counts requests and releases: a worker's faces are kept only for the request that started it. */
	private static int generation;
	private static final @Nullable Texture[] faces = new Texture[4];
	private static int n;
	private static @Nullable Texture vignette;
	private static final LiveTurn TURN = new LiveTurn();
	private static LivePano.@Nullable Mesh mesh;
	/** Since when it shows (0: not yet), and whether the flat backdrop showed before it (then it fades in). */
	private static long since;
	private static boolean flatBefore;
	private static boolean logged;
	/** The render thread's time spent putting the faces on the GPU, and over how many frames (for the log). */
	private static long uploadNanos;
	private static int uploadFrames;

	/** Four faces of size {@code n}, in the write layout. */
	record Faces(int n, int w, int h, int[][] pixels) {
	}

	private LiveFallback() {
	}

	/** Starts making the faces on a thread of their own (once, until {@link #release}). Any thread. */
	static synchronized void request() {
		if (asked) {
			return;
		}
		asked = true;
		int gen = ++generation;
		Thread t = new Thread(() -> {
			long t0 = System.nanoTime();
			try {
				Faces f = make();
				boolean kept = false;
				if (f != null) {
					synchronized (LiveFallback.class) {
						// Let go meanwhile (Live showed first, a world): dropped, never left in memory.
						if (asked && generation == gen) {
							made = f;
							kept = true;
						}
					}
				}
				if (f != null && kept) {
					FlintLog.LOGGER.info("Flint: the game's own panorama is ready behind Live's first picture ({} faces, {} ms)", f.n(),
						(System.nanoTime() - t0) / 1_000_000);
				} else if (f == null) {
					FlintLog.LOGGER.info("Flint: the game's own panorama couldn't be read; the flat backdrop shows until Live is ready");
				}
			} catch (RuntimeException | LinkageError | OutOfMemoryError e) {
				FlintLog.LOGGER.debug("Flint: the game's own panorama couldn't be made", e);
			}
		}, "Flint live first picture");
		t.setDaemon(true);
		// Normal priority: a short task (0.1 to 0.5 s of one core, once) that must be done by the title's first frame. At low
		// priority a busy machine starved it for 10 s (proof 12-22: a second game and builds running, CPU at 94 %).
		t.setPriority(Thread.NORM_PRIORITY);
		t.start();
	}

	/** Whether it was asked for and not let go. */
	static boolean asked() {
		return asked;
	}

	/**
	 * Draws the turning panorama over w × h at {@code alpha} (0..255; it fades in over the flat backdrop when it comes late),
	 * turning when {@code turn} at the game's Panorama Speed {@code speed}; false when it isn't ready (nothing drawn). The first
	 * draw puts the faces on the GPU ({@link #uploadsNow}); it shows once all four are up. Render thread.
	 */
	static boolean draw(Canvas c, int wPx, int hPx, int alpha, long now, boolean turn, double speed) {
		if (faces[3] == null) {
			Faces f = uploading;
			if (f == null) {
				f = made;
				if (f == null) {
					flatBefore = true;
					return false;
				}
				made = null;
				uploading = f;
			}
			long t0 = System.nanoTime();
			for (int k = uploadsNow(flatBefore, waiting()); k > 0; k--) {
				uploadNext(f);
			}
			uploadNanos += System.nanoTime() - t0;
			uploadFrames++;
			if (faces[3] == null) {
				return false;
			}
			uploading = null;
		}
		if (since == 0) {
			since = flatBefore ? now : now - FADE;
		}
		int a = (int) (alpha * Math.min(1, (now - since) / (float) FADE));
		if (a <= 0) {
			return true;
		}
		LivePano.Mesh m = mesh;
		if (m == null) {
			m = new LivePano.Mesh();
			mesh = m;
		}
		m.build(TURN.advance(now, turn, speed), wPx, hPx, n);
		int tint = Math.min(255, a) << 24 | 0xFFFFFF;
		for (int k = 0; k < 4; k++) {
			Texture t = faces[k];
			if (t != null && m.quads[k] > 0) {
				c.frame().quads(t, m.xy[k], m.uv[k], m.quads[k], tint);
			}
		}
		Texture v = vignette;
		if (v != null) {
			c.frame().blit(v, 0, 0, 0, 0, wPx, hPx, 128, 128, 128, 128, tint);
		}
		if (!logged) {
			logged = true;
			FlintLog.LOGGER.info("Flint: the game's own panorama shows until Live's first picture is ready (put on the GPU in {} ms over {} {})",
				uploadNanos / 1_000_000, uploadFrames, uploadFrames == 1 ? "frame" : "frames");
		}
		return true;
	}

	/** Whether it is on the GPU (it has been drawn). */
	static boolean shown() {
		return faces[3] != null;
	}

	/**
	 * How many of the {@code left} faces go on the GPU this frame. Made while the game loaded, nothing shown yet (the menu's
	 * first frame, a long one anyway): all of them, so that first frame is the panorama, never the flat backdrop (proof 12-22:
	 * one a frame left 1.8.9's first title frames flat). Made late, the flat backdrop already showing: one a frame, never a
	 * long frame in the middle of the menu (it fades in after). Pure.
	 */
	static int uploadsNow(boolean flatShown, int left) {
		return flatShown ? Math.min(1, left) : Math.max(0, left);
	}

	/** The faces not on the GPU yet. Render thread. */
	private static int waiting() {
		int left = 0;
		for (Texture t : faces) {
			if (t == null) {
				left++;
			}
		}
		return left;
	}

	/** Puts the next face of {@code f} on the GPU (the vignette with the last), and lets its pixels go. Render thread. */
	private static void uploadNext(Faces f) {
		for (int k = 0; k < 4; k++) {
			if (faces[k] == null) {
				faces[k] = Texture.uploadFixed("live/game-pano-f" + k, f.w(), f.h(), f.pixels()[k], true);
				f.pixels()[k] = new int[0];
				if (k == 3) {
					n = f.n();
					if (vignette == null) {
						vignette = Texture.upload("live/game-pano-vignette", 128, 128, LivePano.vignetteTexture(128, 0.12F), true);
					}
				}
				return;
			}
		}
	}

	/** Lets it go (Live shows by itself now, a world, another background); a later {@link #request} makes it again. Render thread. */
	static synchronized void release() {
		generation++;
		asked = false;
		made = null;
		uploading = null;
		since = 0;
		uploadNanos = 0;
		uploadFrames = 0;
		flatBefore = false;
		TURN.reset();
		for (int k = 0; k < 4; k++) {
			Texture t = faces[k];
			faces[k] = null;
			if (t != null) {
				t.release();
			}
		}
		Texture v = vignette;
		vignette = null;
		if (v != null) {
			v.release();
		}
		mesh = null;
	}

	// ------------------------------------------------------------------------------------------------------- the pictures

	private static @Nullable Faces make() {
		int[][] cube = new int[6][];
		int side = 0;
		File[] stored = assetFiles();
		for (int k = 0; k < 6; k++) {
			BufferedImage img = read(stored != null ? stored[k] : null, k);
			if (img == null || img.getWidth() != img.getHeight() || img.getWidth() < 16 || side != 0 && img.getWidth() != side) {
				return null;
			}
			side = img.getWidth();
			cube[k] = img.getRGB(0, 0, side, side, null, 0, side);
		}
		int size = GamePanorama.faceSize(side);
		int[][] px = GamePanorama.faces(cube, side, size);
		for (int[] face : px) {
			for (int i = 0; i < face.length; i++) {
				face[i] = Texture.WRITE_LAYOUT.from(face[i] | 0xFF000000);
			}
		}
		return new Faces(size, LivePano.textureWidth(size), LivePano.textureHeight(size), px);
	}

	/**
	 * The six pictures' files in the launcher's asset store for this game ({@code <assets>/objects/<hh>/<hash>}, the hashes from
	 * {@code <assets>/indexes/<id>.json}), or null when the store or the index doesn't have them.
	 */
	private static File @Nullable [] assetFiles() {
		String[] args = launchArguments();
		String dir = argAfter(args, "--assetsDir");
		String index = argAfter(args, "--assetIndex");
		if (dir == null || index == null) {
			return null;
		}
		File idx = new File(new File(dir, "indexes"), index + ".json");
		if (!idx.isFile()) {
			return null;
		}
		try {
			String json = Files.readString(idx.toPath(), StandardCharsets.UTF_8);
			File objects = new File(dir, "objects");
			File[] out = new File[6];
			for (int k = 0; k < 6; k++) {
				String h = hash(json, PICTURES + k + ".png");
				if (h == null) {
					return null;
				}
				out[k] = new File(new File(objects, h.substring(0, 2)), h);
			}
			return out;
		} catch (java.io.IOException | RuntimeException e) {
			return null;
		}
	}

	/** Picture {@code k}: from the asset store when it has it (modern lines keep only a stand-in in the jar), else the game jar. */
	private static @Nullable BufferedImage read(@Nullable File f, int k) {
		if (f != null) {
			try {
				BufferedImage img = f.isFile() ? ImageIO.read(f) : null;
				if (img != null && img.getWidth() >= 16) {
					return img;
				}
			} catch (java.io.IOException | RuntimeException e) {
				// The jar's, below.
			}
		}
		try (InputStream in = LiveFallback.class.getClassLoader().getResourceAsStream("assets/" + PICTURES + k + ".png")) {
			return in == null ? null : ImageIO.read(in);
		} catch (java.io.IOException | RuntimeException e) {
			return null;
		}
	}

	/** The game's launch arguments (the loader's, else the JVM's command line split at spaces), never null. */
	private static String[] launchArguments() {
		try {
			Class<?> loader = Class.forName("net.fabricmc.loader.api.FabricLoader");
			Object instance = loader.getMethod("getInstance").invoke(null);
			Object args = loader.getMethod("getLaunchArguments", boolean.class).invoke(instance, false);
			if (args instanceof String[] a && a.length > 0) {
				return a;
			}
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			// The JVM's command line below.
		}
		return commandLine(System.getProperty("sun.java.command", ""));
	}

	/**
	 * The JVM's command line as arguments: split before each {@code --name}, so a path with spaces stays whole (a value never
	 * starts with "--"). Pure.
	 */
	static String[] commandLine(String line) {
		java.util.List<String> out = new java.util.ArrayList<>();
		for (String part : (" " + line).split(" (?=--)")) {
			String p = part.trim();
			if (p.isEmpty()) {
				continue;
			}
			int space = p.indexOf(' ');
			if (p.startsWith("--") && space > 0) {
				out.add(p.substring(0, space));
				out.add(p.substring(space + 1).trim());
			} else {
				out.add(p);
			}
		}
		return out.toArray(new String[0]);
	}

	/** The value after {@code name} in {@code args}, or null. Pure. */
	static @Nullable String argAfter(String[] args, String name) {
		for (int i = 0; i + 1 < args.length; i++) {
			if (args[i].equals(name)) {
				String v = args[i + 1];
				return v.isEmpty() ? null : v;
			}
		}
		return null;
	}

	private static final Pattern HASH = Pattern.compile("\"hash\"\\s*:\\s*\"([0-9a-f]{40})\"");

	/** The hash of {@code path} in an asset index's JSON ({@code "path": {"hash": "...", ...}}), or null. Pure. */
	static @Nullable String hash(String json, String path) {
		int at = json.indexOf("\"" + path + "\"");
		if (at < 0) {
			return null;
		}
		int end = json.indexOf('}', at);
		Matcher m = HASH.matcher(json.substring(at, end < 0 ? json.length() : end));
		return m.find() ? m.group(1) : null;
	}
}

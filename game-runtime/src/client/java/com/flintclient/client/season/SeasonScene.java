package com.flintclient.client.season;

import com.flintclient.client.FlintLog;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Palette;
import com.flintclient.client.ui.Motion;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.jspecify.annotations.Nullable;

/**
 * What the season draws: the Village as a slowly turning Minecraft-style cube panorama behind Flint's menus (the only title
 * background while a season is on: the menu artwork and the launch's wallpaper wait, untouched, for the season to end), a calm
 * pixel snowfall over it, and a short pixel firework behind the menus at 00:00 on Jan 1. Never on the UI (audit G10): Flint's
 * mark is always the plain three-facet mark (no snow cap, owner), no button, window or icon gets frost or snow, no line or
 * badge over the logo (no "Winter Event", greeting or countdown: G8 ruled the season chip out of the launcher's bar too),
 * and nothing glows (no-glow rule: no light bulbs, no sparkle trails).
 *
 * <p>The panorama is the cube's four side faces side by side in one texture (and a sliver of the first face again after the
 * last, so the turn wraps with no seam), decoded on a worker from Flint's start and uploaded by the first frame that draws it.
 * It is drawn as thin vertical columns, each the exact perspective slice of the cube wall it looks at (the walls are vertical
 * and the view level, so each column is one straight textured quad): a true cube panorama, through the one textured blit every
 * line has. Its turn and the snow are functions of the clock, never of a frame count: they never reset when the
 * screen changes, run the same at any frame rate and allocate nothing per frame. With the season off nothing here runs.
 * Platform-free (every line, 1.8.9 included).
 */
public final class SeasonScene {
	/**
	 * Texels per face: 2016, so the strip (4 faces and the sliver) is 8128 wide, inside the 8192 every GPU takes. It is
	 * crisp at 1080p and 1440p and about twice as sharp as the old 1024 at 4K.
	 */
	static final int FACE = 2016;
	/** The first face's first texels again after the fourth, so a column crossing the 3-to-0 edge reads on. */
	static final int SLIVER = 64;
	static final int STRIP_W = FACE * 4 + SLIVER;
	/** Texture coordinates are passed ×SUB (whole numbers of 1/SUB texel), for sub-texel columns through the int blit. */
	private static final int SUB = 64;
	/** tan of half the vertical field of view: below tan 35.26° (0.707), so only the side walls are ever in view. */
	static final double TAN_HALF_V = 0.62;
	/** Degrees a second: one turn in a little under four minutes (calm, like Minecraft's own). */
	private static final double DEG_PER_SEC = 1.6;
	/**
	 * Pixels per column, each one quad whose height is the wall's scale at its centre. Thin on purpose: at 16 px columns
	 * (160 across a 2560 window) a slanted edge stepped visibly at every column; at 2 px the step is under a pixel, and the
	 * quads (about 1300 on a 2560 window, batched into one draw) cost nothing measurable.
	 */
	private static final int COLUMN_PX = 2;

	private static final long T0 = System.nanoTime();

	private static @Nullable Texture texture;
	private static @Nullable String textureSet;
	private static @Nullable CompletableFuture<int[]> decoding;
	private static @Nullable String decodingSet;
	private static boolean waitedFirst;
	/** A set that couldn't be read: not tried again this session (the menu's own artwork shows instead). */
	private static @Nullable String failedSet;

	private SeasonScene() {
	}

	/**
	 * Starts decoding this season's panorama on a worker (Flint's start, while Minecraft loads, and each time a world is left),
	 * when a season is on and Winter is the menu background picked: with Flint Live (the default) its 65 MB are never decoded.
	 * Picking Winter later decodes it then ({@link #texture}), with the menu's own artwork until it is up (no first-frame wait).
	 */
	public static void start() {
		try {
			if (Season.on() && (com.flintclient.client.backdrop.LiveBackdrop.pick() == com.flintclient.client.control.model.MenuBackground.WINTER
				|| com.flintclient.client.control.LookChoice.isOld(com.flintclient.client.control.LookChoice.Part.BACKGROUND))) {
				want(setFor(Season.current()));
			} else {
				waitedFirst = true;
			}
		} catch (RuntimeException | LinkageError e) {
			FlintLog.LOGGER.warn("Flint: the season couldn't start", e);
		}
	}

	static String setFor(Season.Id id) {
		return id == Season.Id.CHRISTMAS ? "christmas" : "winter";
	}

	private static synchronized void want(String set) {
		if (set.equals(textureSet) || set.equals(decodingSet) || set.equals(failedSet)) {
			return;
		}
		decodingSet = set;
		CompletableFuture<int[]> future = new CompletableFuture<>();
		decoding = future;
		Thread worker = new Thread(() -> {
			int[] pixels = null;
			try {
				pixels = strip(set);
			} catch (Exception | LinkageError e) {
				FlintLog.LOGGER.warn("Flint: the {} panorama couldn't be read", set, e);
			}
			future.complete(pixels);
		}, "Flint season panorama");
		worker.setDaemon(true);
		// Below the game: leaving a world through a proxy server switch starts one while the next world loads.
		worker.setPriority(com.flintclient.client.perf.ThreadPriority.BACKGROUND);
		worker.start();
	}

	/** The four side faces of {@code set} side by side (and the sliver), in the texture's write layout. */
	private static int[] strip(String set) throws java.io.IOException {
		ImageIO.setUseCache(false);
		int[] out = new int[STRIP_W * FACE];
		for (int i = 0; i < 4; i++) {
			BufferedImage face;
			try (InputStream in = SeasonScene.class.getResourceAsStream("/assets/flintclient/textures/gui/season/" + set + "/panorama_" + i + ".jpg")) {
				if (in == null) {
					FlintLog.LOGGER.warn("Flint season: the {} panorama isn't in this jar", set);
					return null;
				}
				face = ImageIO.read(in);
			}
			if (face == null) {
				return null;
			}
			if (face.getWidth() != FACE || face.getHeight() != FACE) {
				BufferedImage scaled = new BufferedImage(FACE, FACE, BufferedImage.TYPE_INT_ARGB);
				Graphics2D g = scaled.createGraphics();
				g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
				g.drawImage(face, 0, 0, FACE, FACE, null);
				g.dispose();
				face = scaled;
			}
			face.getRGB(0, 0, FACE, FACE, out, i * FACE, STRIP_W);
		}
		for (int y = 0; y < FACE; y++) {
			System.arraycopy(out, y * STRIP_W, out, y * STRIP_W + 4 * FACE, SLIVER);
		}
		for (int i = 0; i < out.length; i++) {
			out[i] = Texture.WRITE_LAYOUT.from(out[i] | 0xFF000000);
		}
		return out;
	}

	/** The panorama texture for the season now: a finished decoding is uploaded (render thread); null until there is one. */
	private static @Nullable Texture texture(Season.Id id) {
		want(setFor(id));
		CompletableFuture<int[]> pending = decoding;
		if (pending != null) {
			if (texture == null && !waitedFirst && !inWorld) {
				// The very first frame waits for its decoding (long done by then: it started with Flint, or when the world was
				// left), so the first menu is already the Village, never a frame of something else. Never inside a world.
				waitedFirst = true;
				try {
					pending.get(3, TimeUnit.SECONDS);
				} catch (Exception e) {
					// Still decoding: drawn as soon as it's there.
				}
			}
			if (pending.isDone()) {
				int[] pixels = pending.getNow(null);
				String set = decodingSet;
				synchronized (SeasonScene.class) {
					decoding = null;
					decodingSet = null;
				}
				if (pixels == null) {
					failedSet = set;
				}
				if (pixels != null && set != null) {
					Texture old = texture;
					texture = Texture.uploadFixed("season/panorama_" + set, STRIP_W, FACE, pixels, true);
					textureSet = set;
					FlintLog.LOGGER.info("Flint season: the {} panorama is up", set);
					if (old != null && old != texture) {
						old.release();
					}
				}
			}
		}
		return texture;
	}

	private static double seconds() {
		return (System.nanoTime() - T0) / 1.0e9;
	}

	// ---------- the background ----------

	/** While Flint's title screen draws its background (owner 12-20: no snowfall dots there): the season's picture only. */
	private static boolean calm;

	/** Draws the season's background without its snow, lights, sleigh and fireworks while {@code on}. Render thread. */
	public static void calm(boolean on) {
		calm = on;
	}

	/**
	 * The season's background over the whole {@code wPx × hPx} window under a veil of {@code colour} at {@code veil}: false
	 * (nothing drawn) when no season is on, so the menu's own artwork is drawn exactly as before.
	 */
	public static boolean paintBackdrop(Canvas c, int wPx, int hPx, float veil, int colour) {
		Season.Id id = Season.current();
		if (id == Season.Id.OFF) {
			if (SnowShield.recording) {
				SnowShield.stop();
			}
			return false;
		}
		Texture t = texture(id);
		if (t == null) {
			return false;
		}
		double yaw = Motion.reduced() ? 0.6 : Math.toRadians((seconds() * DEG_PER_SEC) % 360.0);
		paintPanorama(c, t, wPx, hPx, yaw);
		if (veil > 0.0F) {
			c.fill(0, 0, wPx, hPx, Palette.withAlpha(colour, veil));
		}
		// A soft fall at the top and bottom, for the bar and the footer on it.
		c.gradient(0, 0, wPx, hPx / 5, 0x59000000, 0x00000000);
		c.gradient(0, hPx * 3 / 4, wPx, hPx, 0x00000000, 0x66000000);
		if (Season.state().effects() && !calm) {
			// The snow keeps out of the boxes the screen drew last frame (SnowShield), then records this frame's.
			long nowNs = System.nanoTime();
			SnowShield.take(wPx, hPx, nowNs);
			// The clock is read only on the days that need it (plain winter allocates nothing here).
			@Nullable LocalDateTime now = id == Season.Id.NEWYEAR ? Season.state().now() : null;
			Eggs.paintSleigh(c, wPx, hPx);
			Snow.paint(c, wPx, hPx, id == Season.Id.CHRISTMAS ? 1.0F : 0.85F, 1.0F);
			Eggs.paintSquall(c, wPx, hPx);
			if (id == Season.Id.NEWYEAR && now != null) {
				double sinceMidnight = sinceNewYear(now);
				if (sinceMidnight >= 0 && sinceMidnight < Fireworks.LENGTH) {
					Fireworks.paint(c, wPx, hPx, sinceMidnight);
				}
			}
			SnowShield.open(nowNs);
		} else if (SnowShield.recording) {
			// No snow on this screen (calm, or the snow is off): nothing to keep clear, so nothing is recorded.
			SnowShield.stop();
		}
		return true;
	}

	/** Seconds since this year's Jan 1 00:00 when it is Jan 1, else -1. */
	static double sinceNewYear(LocalDateTime now) {
		if (now.getMonthValue() != 1 || now.getDayOfMonth() != 1) {
			return -1;
		}
		return now.getHour() * 3600 + now.getMinute() * 60 + now.getSecond() + now.getNano() / 1.0e9;
	}

	/**
	 * The cube's side walls seen from its centre at {@code yaw} (radians), level: column by column, each the exact slice of the
	 * wall its edges look at.
	 */
	static void paintPanorama(Canvas c, Texture t, int w, int h, double yaw) {
		double f = (h * 0.5) / TAN_HALF_V;
		int colW = COLUMN_PX;
		int tint = c.tint(0xFFFFFFFF);
		double quarter = Math.PI / 2;
		// Every column goes into one array and to the frame in one call: on 1.21.1 and 1.19.x each blit was its own draw call,
		// about 1300 a frame at 2560 px, which cost a slow PC much of its frame rate on every menu. Same quads, same pixels.
		float[] cols = columns(w);
		int n = 0;
		for (int x0 = 0; x0 < w; x0 += colW) {
			int x1 = Math.min(w, x0 + colW);
			double aL = yaw + Math.atan((x0 - w * 0.5) / f);
			double aR = yaw + Math.atan((x1 - w * 0.5) / f);
			double dxC = (x0 + x1) * 0.5 - w * 0.5;
			double aC = yaw + Math.atan(dxC / f);
			long fi = (long) Math.floor(aL / quarter + 0.5);
			int k = (int) Math.floorMod(fi, 4L);
			double uL = k * FACE + (Math.tan(aL - fi * quarter) + 1.0) * 0.5 * FACE;
			double thR = aR - fi * quarter;
			double uR = thR <= Math.PI / 4 ? k * FACE + (Math.tan(thR) + 1.0) * 0.5 * FACE
				: (k + 1) * FACE + (Math.tan(thR - quarter) + 1.0) * 0.5 * FACE;
			long fc = (long) Math.floor(aC / quarter + 0.5);
			double depth = 1.0 / Math.cos(aC - fc * quarter);
			double perPx = depth / Math.sqrt(f * f + dxC * dxC);
			double v0 = FACE * 0.5 * (1.0 - h * 0.5 * perPx);
			double vSpan = FACE * 0.5 * h * perPx;
			int sw = (int) Math.round((uR - uL) * SUB);
			if (sw <= 0) {
				continue;
			}
			int at = n * 6;
			cols[at] = x0;
			cols[at + 1] = x1 - x0;
			cols[at + 2] = (float) (uL * SUB);
			cols[at + 3] = (float) (v0 * SUB);
			cols[at + 4] = sw;
			cols[at + 5] = (int) Math.round(vSpan * SUB);
			n++;
		}
		c.frame().blitColumns(t, cols, n, 0, h, STRIP_W * SUB, FACE * SUB, tint);
	}

	/** The column array, kept between frames (grown, never per frame, when the window is wider than ever before). */
	private static float[] columnArray = new float[0];

	private static float[] columns(int w) {
		int need = (w / COLUMN_PX + 2) * 6;
		if (columnArray.length < need) {
			columnArray = new float[need];
		}
		return columnArray;
	}

	// ---------- over the world (the pause menu) ----------
	// No snow cap on Flint's mark and no frost on a window (audit G10): a season dresses the background, never the UI.

	/**
	 * The pause menu's season: its seasonal details only ({@code screen} is the pause screen). No snowfall and no frost over
	 * the world behind the pause menu or the Right Shift menu any more (owner 12-21): the world shows as it is.
	 */
	public static void paintPauseSeason(Canvas c, int wPx, int hPx, Object screen) {
		if (Season.current() == Season.Id.OFF || !Season.state().effects()) {
			return;
		}
		Eggs.paintSnowman(c, wPx, hPx, screen);
		// The menu draws over all of it: on 26.x a later fill in the same layer would otherwise land over the menu's pictures.
		c.frame().nextLayer();
	}

	/** A click on the title screen, ({@code dx}, {@code dy}) units from the top centre of its logo ({@code markH} tall). */
	public static void titleClicked(double dx, double dy, double markH) {
		if (Season.on()) {
			Eggs.logoClick(dx, dy, markH);
		}
	}

	private static boolean inWorld;

	/**
	 * A world was joined (render thread): the panorama (an 8128 × 2016 texture, 65 MB of video memory) is freed, as Flint's
	 * menu artwork is, so a slow PC's GPU has all of its memory for the game.
	 */
	public static void worldJoined() {
		// No snowfall in a world: the canvas stops recording the UI's boxes for it.
		SnowShield.stop();
		inWorld = true;
		if (texture != null) {
			texture.release();
			texture = null;
			textureSet = null;
		}
		// A decoding no menu took (a world joined straight from start-up, or a server switch through a proxy, which leaves the
		// world for a moment) isn't kept through the world: its 65 MB of pixels go now, and leaving the world decodes again.
		synchronized (SeasonScene.class) {
			decoding = null;
			decodingSet = null;
		}
	}

	/** The world was left (render thread): the panorama is decoded again on a worker, and the next menu frame waits for it. */
	public static void worldLeft() {
		inWorld = false;
		waitedFirst = false;
		start();
	}

	/** Frees the panorama (the season ended while running). Render thread. */
	public static void release() {
		if (texture != null && !Season.on()) {
			texture.release();
			texture = null;
			textureSet = null;
		}
	}
}

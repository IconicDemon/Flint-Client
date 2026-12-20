package com.flintclient.client.season;

import com.flintclient.client.FlintLog;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.FlintFonts;
import com.flintclient.client.render.Palette;
import com.flintclient.client.render.TextLine;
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
 * pixel snowfall over it, a string of warm lights on Christmas Day, a countdown to midnight on New Year's Eve and a short pixel
 * firework at 00:00, and the snow cap on Flint's mark.
 *
 * <p>The panorama is the cube's four side faces side by side in one texture (and a sliver of the first face again after the
 * last, so the turn wraps with no seam), decoded on a worker from Flint's start and uploaded by the first frame that draws it.
 * It is drawn as thin vertical columns, each the exact perspective slice of the cube wall it looks at (the walls are vertical
 * and the view level, so each column is one straight textured quad): a true cube panorama, through the one textured blit every
 * line has. Its turn, the snow and the lights are functions of the clock, never of a frame count: they never reset when the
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

	/** Starts decoding this season's panorama on a worker (Flint's start, while Minecraft loads), when a season is on. */
	public static void start() {
		try {
			if (Season.on()) {
				want(setFor(Season.current()));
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

	/**
	 * The season's background over the whole {@code wPx × hPx} window under a veil of {@code colour} at {@code veil}: false
	 * (nothing drawn) when no season is on, so the menu's own artwork is drawn exactly as before.
	 */
	public static boolean paintBackdrop(Canvas c, int wPx, int hPx, float veil, int colour) {
		Season.Id id = Season.current();
		if (id == Season.Id.OFF) {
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
		if (Season.state().effects()) {
			// The clock is read only on the days that need it (plain winter allocates nothing here).
			@Nullable LocalDateTime now = id == Season.Id.WINTER ? null : Season.state().now();
			if (id == Season.Id.CHRISTMAS && now != null && now.getMonthValue() == 12 && now.getDayOfMonth() == 25) {
				paintLights(c, wPx, hPx);
			}
			Eggs.paintSleigh(c, wPx, hPx);
			Snow.paint(c, wPx, hPx, id == Season.Id.CHRISTMAS ? 1.0F : 0.85F, 1.0F);
			Eggs.paintSquall(c, wPx, hPx);
			if (id == Season.Id.NEWYEAR && now != null) {
				double sinceMidnight = sinceNewYear(now);
				if (sinceMidnight >= 0 && sinceMidnight < Fireworks.LENGTH) {
					Fireworks.paint(c, wPx, hPx, sinceMidnight);
				}
			}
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

	// ---------- Christmas Day: a string of warm lights along the top ----------

	private static final int[] BULBS = {0xFFF08A24, 0xFFFFF4E0, 0xFFFFC857, 0xFFE8572A, 0xFFFFF4E0};

	static void paintLights(Canvas c, int w, int h) {
		int u = Math.max(1, Math.round(h / 540.0F));
		int swags = w > h * 1.5F ? 5 : 4;
		float span = w / (float) swags;
		float sag = h * 0.055F;
		int top = -u;
		double t = seconds();
		// The wire: a dark pixel line along each swag, a run of the same height drawn as one quad.
		int runFrom = 0;
		int runY = Integer.MIN_VALUE;
		for (int x = 0; x <= w; x += u * 2) {
			float p = (x % span) / span * 2.0F - 1.0F;
			int y = x >= w ? Integer.MAX_VALUE : top + Math.round(sag * (1.0F - p * p));
			if (y != runY) {
				if (runY != Integer.MIN_VALUE) {
					c.fill(runFrom, runY, x, runY + u, 0xE01A1410);
				}
				runFrom = x;
				runY = y;
			}
		}
		// The bulbs, hanging off it, each breathing slowly on its own beat.
		int perSwag = 7;
		for (int s = 0; s < swags; s++) {
			for (int b = 1; b < perSwag; b++) {
				float p = b / (float) perSwag * 2.0F - 1.0F;
				int x = Math.round(s * span + (p + 1.0F) * 0.5F * span);
				int y = top + Math.round(sag * (1.0F - p * p)) + u;
				int i = s * perSwag + b;
				float glow = 0.70F + 0.30F * (float) Math.sin(t * 1.3 + i * 1.9);
				int colour = BULBS[i % BULBS.length];
				c.fill(x - u, y, x + u * 2, y + u, 0xFF2A2420);
				c.fill(x - u * 3, y, x + u * 4, y + u * 8, Palette.withAlpha(colour, 0.10F * glow));
				c.fill(x - u * 2, y + u, x + u * 3, y + u * 7, Palette.withAlpha(colour, 0.16F * glow));
				c.fill(x - u, y + u, x + u * 2, y + u * 6, Palette.withAlpha(colour, glow));
			}
		}
	}

	// ---------- the line over the logo ----------

	private static final TextLine LINE = new TextLine(FlintFonts.STRONG, "");
	private static long lineSecond = Long.MIN_VALUE;

	/**
	 * The season's line, centred over the title screen's logo: Christmas Eve and Merry Christmas, the countdown on New Year's Eve,
	 * Happy New Year on Jan 1. Nothing (false) otherwise, or with the season off.
	 */
	public static boolean paintGreeting(Canvas c, int centerPx, int baselinePx) {
		Season.Id id = Season.current();
		if (id == Season.Id.OFF) {
			return false;
		}
		if (id == Season.Id.WINTER) {
			// The same line all season: no clock read per frame.
			LINE.set(Season.WINTER_LINE);
			lineSecond = Long.MIN_VALUE;
		} else {
			LocalDateTime now = Season.state().now();
			long second = now.toLocalDate().toEpochDay() * 86400L + now.toLocalTime().toSecondOfDay();
			if (second != lineSecond) {
				lineSecond = second;
				LINE.set(Season.greeting(id, now));
			}
		}
		if (LINE.text().isEmpty()) {
			return false;
		}
		int tw = c.width(LINE);
		int u = Math.max(1, c.px(1.0F));
		c.textCentered(LINE, centerPx, baselinePx, Palette.TEXT);
		// An orange spark each side: the brand's accent, small.
		int cy = baselinePx - Math.round(c.px(3.0F));
		for (int side = -1; side <= 1; side += 2) {
			int x = centerPx + side * (tw / 2 + u * 6);
			c.fill(x - u, cy - u * 2, x + u, cy + u * 2, Palette.ACCENT);
			c.fill(x - u * 2, cy - u, x + u * 2, cy + u, Palette.ACCENT);
		}
		return true;
	}

	// ---------- the snow cap on Flint's mark ----------

	/** Whether Flint's mark wears its snow cap (a season is on). */
	public static boolean capped() {
		return Season.on();
	}

	/**
	 * Snow on the top of Flint's mark ({@code w × h} pixels at {@code x, y}; the mark is a diamond, its peak at the top centre and
	 * its widest at 48 % down): a cap over the top 19 to 24 %, its lower edge in soft drips, a pale frost line under it.
	 */
	public static void snowCap(Canvas c, int x, int y, int w, int h, float alpha) {
		if (h < 12) {
			return;
		}
		int snow = Palette.withAlpha(0xFFF7FAFF, alpha);
		int frost = Palette.withAlpha(0xFFB9D7EE, alpha * 0.85F);
		float half = w * 0.5F;
		float widest = h * 0.48F;
		for (int col = 0; col < w; col++) {
			float cx = col + 0.5F;
			float edge = widest * Math.abs(cx - half) / half;
			float xf = cx / w;
			float bottom = h * (0.185F + 0.050F * (0.5F + 0.5F * (float) Math.cos(xf * Math.PI * 2.0 * 2.5)));
			int top = (int) Math.ceil(edge + 0.35F);
			int low = Math.round(bottom);
			if (low <= top) {
				continue;
			}
			c.fill(x + col, y + top, x + col + 1, y + low, snow);
			c.fill(x + col, y + low, x + col + 1, y + low + Math.max(1, h / 40), frost);
		}
	}

	/**
	 * Frost along a window's top edge from {@code x0} to {@code x1} at {@code y} (pixels; {@code u} pixels a unit), when a season
	 * is on: a pale rime line and small icicles of a few lengths hanging from it.
	 */
	public static void frostEdge(Canvas c, int x0, int y, int x1, int u) {
		if (!Season.on() || x1 - x0 < u * 12) {
			return;
		}
		// Rime along the edge: a bright line with a soft fall under it.
		c.fill(x0, y, x1, y + u, 0x8CF2F8FF);
		c.gradient(x0, y + u, x1, y + u * 4, 0x30DCEBFA, 0x00DCEBFA);
		// Icicles in uneven groups: a wide root tapering to a point, some long, most short, gaps between.
		int x = x0 + u * 6;
		for (int i = 0; x < x1 - u * 6; i++) {
			int n = i * 0x9E3779B1;
			n ^= n >>> 15;
			n *= 0x85EBCA6B;
			n ^= n >>> 13;
			int len = 2 + (n >>> 4 & 7) % 6;
			c.fill(x - u, y + u, x + u * 2, y + u * 2, 0x80EEF6FF);
			c.fill(x, y + u * 2, x + u, y + u * (1 + len), 0x70EEF6FF);
			c.fill(x, y + u * (1 + len), x + u, y + u * (2 + len), 0x38EEF6FF);
			x += u * (5 + (n >>> 9 & 15));
		}
	}

	/** A light snowfall over a menu shown over the world (the pause menu), when a season is on with its effects. */
	public static void paintMenuSnow(Canvas c, int wPx, int hPx) {
		if (Season.current() == Season.Id.OFF || !Season.state().effects()) {
			return;
		}
		// Frost along the top edge, then a thinner snowfall than the title's.
		c.gradient(0, 0, wPx, Math.max(1, hPx / 9), 0x26DCEBFA, 0x00DCEBFA);
		Snow.paint(c, wPx, hPx, 0.45F, 0.75F);
	}

	/** The pause menu's season: {@link #paintMenuSnow} and the menu's own seasonal details; {@code screen} is the pause screen. */
	public static void paintPauseSeason(Canvas c, int wPx, int hPx, Object screen) {
		if (Season.current() == Season.Id.OFF || !Season.state().effects()) {
			return;
		}
		paintMenuSnow(c, wPx, hPx);
		Eggs.paintSnowman(c, wPx, hPx, screen);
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

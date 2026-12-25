package com.flintclient.client.ui;

import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Palette;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.concurrent.CompletableFuture;
import javax.imageio.ImageIO;
import org.jspecify.annotations.Nullable;

/**
 * The background behind Flint's main menu and its pages, on Minecraft 1.8.9: Flint's menu artwork (the same picture as on
 * every line), scaled to cover the window (aspect kept, centred, cropped only on the overflowing side), under a light dark
 * veil. One textured quad and one fill. 1.8.9's resource packs don't see a mod's own files, so the artwork is Flint's own
 * texture: decoded on a worker while the game starts ({@link #preload}), uploaded at the first frame that draws it, and kept
 * (small next to 1.8.9's own), so nothing is released when a world starts. Until it is there (or in a jar without it) the
 * veil's colour is drawn alone.
 */
public final class Backdrop {
	private static final String ARTWORK = "textures/gui/menu_background.png";
	private static final int ARTWORK_W = 1600;
	private static final int ARTWORK_H = 900;

	/** Veil strength on the main menu (the artwork is already dark) and on text-heavy pages. */
	public static final float MENU = 0.16F;
	public static final float PAGE = 0.42F;

	private static final float[] CROP = new float[4];
	private static @Nullable Texture artwork;
	private static @Nullable CompletableFuture<int @Nullable []> decoding;
	private static boolean missing;

	private Backdrop() {
	}

	/** The part of the artwork shown in a {@code w}×{@code h} window, as {u, v, width, height} in artwork pixels, into {@code into}. */
	static float[] cover(int w, int h, float[] into) {
		float scale = Math.max(w / (float) ARTWORK_W, h / (float) ARTWORK_H);
		float visibleW = w / scale;
		float visibleH = h / scale;
		into[0] = (ARTWORK_W - visibleW) / 2.0F;
		into[1] = (ARTWORK_H - visibleH) / 2.0F;
		into[2] = visibleW;
		into[3] = visibleH;
		return into;
	}

	public static void paint(Canvas c, int widthGui, int heightGui, float veil) {
		// As on every line: the main menu shows the picture as it is in every theme; a light theme washes only a page whose text
		// is drawn straight on it.
		if (veil <= MENU) {
			paintArtwork(c, widthGui, heightGui, veil, 0.0F, shade());
		} else if (Palette.light()) {
			float wash = Math.min(0.85F, veil + 0.55F);
			paintArtwork(c, widthGui, heightGui, wash, wash, Palette.BACKGROUND_TOP);
		} else {
			paintArtwork(c, widthGui, heightGui, veil, veil, Palette.BACKGROUND_TOP);
		}
	}

	/** The artwork behind a window ({@link #windowVeil}): the picture in view, the window's panels carrying its text. */
	public static void paintBehindWindow(Canvas c, int widthGui, int heightGui) {
		float veil = windowVeil(Palette.light());
		paintArtwork(c, widthGui, heightGui, veil, veil, shade());
	}

	/** The veil over the artwork behind a window: dimmed a little in the dark in every theme (as on every line). Pure. */
	static float windowVeil(boolean light) {
		return PAGE;
	}

	/** The colour the main menu's background is shaded towards: a dark theme's background, or near black under a light theme. */
	static int shade() {
		return Palette.light() ? 0xFF08080A : Palette.BACKGROUND_TOP;
	}

	/** The ink for text drawn straight on the main menu's picture: the theme's own, or a light one under a light theme. */
	public static int inkOnArt(int themed, boolean muted) {
		if (!Palette.light()) {
			return themed;
		}
		return muted ? 0xD9E6E2DC : 0xFFF7F4EF;
	}

	/**
	 * The menu background under a veil of {@code colour} at {@code veil} (the Old UI's wallpaper, when this launch has one, at
	 * {@code wallpaperVeil}: none on the main menu, as in 1.0.8).
	 */
	private static void paintArtwork(Canvas c, int widthGui, int heightGui, float veil, float wallpaperVeil, int colour) {
		paintArtworkLayer(c, widthGui, heightGui, veil, wallpaperVeil, colour);
		com.flintclient.client.backdrop.LiveBackdrop.paintFading(c, c.px(widthGui + 1), c.px(heightGui + 1));
		// The whole background (the season's snow and fireworks too) stays under the screen: a screen that draws its backdrop in
		// its own pass would otherwise share a layer with its rows and buttons, where 26.x orders fills after pictures.
		c.frame().nextLayer();
	}

	private static void paintArtworkLayer(Canvas c, int widthGui, int heightGui, float veil, float wallpaperVeil, int colour) {
		// One unit past each edge, as on every line (a screen's size in units is the window's rounded down).
		int w = c.px(widthGui + 1);
		int h = c.px(heightGui + 1);
		// Appearance > Menu background: Flint Live (its still from disk until the scene is built), the season, or the classic
		// artwork. The Old UI's title background (ui.look background "old") reads as Classic (LiveBackdrop.pick) and shows 1.0.8's
		// per-launch wallpaper (MenuWallpaper) in place of the artwork.
		com.flintclient.client.control.model.MenuBackground pick = com.flintclient.client.backdrop.LiveBackdrop.pick();
		if (pick == com.flintclient.client.control.model.MenuBackground.LIVE) {
			if (!com.flintclient.client.backdrop.LiveBackdrop.paint(c, w, h, veil, colour)) {
				// Too small to draw Live: the theme's flat colour, never the artwork, so nothing else shows while Live is the pick.
				c.fill(0, 0, w, h, Palette.withAlpha(Palette.BACKGROUND_TOP, 1.0F));
			}
			return;
		} else {
			com.flintclient.client.backdrop.LiveBackdrop.rest();
		}
		// Winter picked (until January 1): the season's turning Village is the only background (the artwork waits).
		// Winter picked, or the Old UI's background while a season is on (as 1.0.8; its wallpaper after January 1).
		if ((pick == com.flintclient.client.control.model.MenuBackground.WINTER || com.flintclient.client.control.LookChoice.isOld(com.flintclient.client.control.LookChoice.Part.BACKGROUND))
			&& com.flintclient.client.season.SeasonScene.paintBackdrop(c, w, h, veil, colour)) {
			return;
		}
		// The Old UI's wallpaper for this launch (1.0.8's look), when there is one; the artwork otherwise.
		if (MenuWallpaper.paint(c, w, h, wallpaperVeil, colour)) {
			return;
		}
		Texture texture = artwork();
		if (texture != null) {
			float[] crop = cover(w, h, CROP);
			c.frame().blit(texture, 0, 0, crop[0], crop[1], w, h, Math.round(crop[2]), Math.round(crop[3]), ARTWORK_W, ARTWORK_H, c.tint(0xFFFFFFFF));
			c.fill(0, 0, w, h, Palette.withAlpha(colour, veil));
		} else {
			c.fill(0, 0, w, h, Palette.withAlpha(Palette.BACKGROUND_TOP, 1.0F));
		}
	}

	/** The artwork's texture once its pixels are decoded (uploaded here, on the render thread), else null. */
	private static @Nullable Texture artwork() {
		if (artwork != null || missing) {
			return artwork;
		}
		preload();
		CompletableFuture<int @Nullable []> pending = decoding;
		if (pending == null || !pending.isDone()) {
			return null;
		}
		int[] argb = pending.getNow(null);
		decoding = null;
		if (argb == null) {
			missing = true;
			return null;
		}
		artwork = Texture.upload("backdrop", ARTWORK_W, ARTWORK_H, argb, true);
		return artwork;
	}

	/** Starts decoding the artwork on a worker (from Flint's start, so the first menu frame doesn't wait for it). Any thread. */
	public static synchronized void preload() {
		if (artwork != null || missing || decoding != null) {
			return;
		}
		CompletableFuture<int @Nullable []> future = new CompletableFuture<>();
		decoding = future;
		Thread worker = new Thread(() -> future.complete(decode()), "Flint menu artwork");
		worker.setDaemon(true);
		worker.setPriority(com.flintclient.client.perf.ThreadPriority.BACKGROUND);
		worker.start();
	}

	/** The artwork's ARGB pixels at its full size, or null when this jar doesn't carry it (or it can't be read). */
	private static int @Nullable [] decode() {
		try (InputStream in = Backdrop.class.getResourceAsStream("/assets/flintclient/" + ARTWORK)) {
			BufferedImage image = in == null ? null : ImageIO.read(in);
			if (image == null || image.getWidth() != ARTWORK_W || image.getHeight() != ARTWORK_H) {
				return null;
			}
			return image.getRGB(0, 0, ARTWORK_W, ARTWORK_H, null, 0, ARTWORK_W);
		} catch (Exception | LinkageError e) {
			return null;
		}
	}

	/** Nothing to free on 1.8.9 (see the class comment). */
	public static void release() {
	}
}

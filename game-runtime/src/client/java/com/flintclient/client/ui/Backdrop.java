package com.flintclient.client.ui;

import com.flintclient.client.FlintClient;
import com.flintclient.client.graphics.GpuResourceTracker;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Palette;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import com.flintclient.client.compat.RenderPipelines;
import com.flintclient.client.compat.SimpleTexture;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

/**
 * The background behind every Flint screen: Flint's menu artwork, scaled to cover the window (aspect
 * ratio kept, centred, cropped only on the overflowing side; never stretched, never letterboxed),
 * under a light dark veil so text and controls stay readable. One textured quad and one fill.
 *
 * <p>While a world is played the artwork's texture can be released (the {@code menuResources} module).
 * When the world is left it's decoded again on a worker thread, and the first menu frame uploads that
 * result, exactly as Minecraft would have loaded it; if it isn't ready, drawing loads it the usual way.
 */
public final class Backdrop {
	private static final Identifier ARTWORK = Identifier.fromNamespaceAndPath(FlintClient.MOD_ID, "textures/gui/menu_background.png");
	private static final int ARTWORK_W = 1600;
	private static final int ARTWORK_H = 900;
	/** The artwork's texture as Minecraft loads it: one RGBA8 level. */
	private static final long ARTWORK_BYTES = GpuResourceTracker.rgba8(ARTWORK_W, ARTWORK_H);

	/** Veil strength on the main menu (the artwork is already dark) and on text-heavy pages. */
	public static final float MENU = 0.16F;
	public static final float PAGE = 0.42F;

	/** The crop of the current frame, reused (render thread only). */
	private static final float[] CROP = new float[4];
	/** The texture was released and hasn't been put back yet. */
	private static boolean released;
	/** Counted as a live texture (from the first draw that loads it until it's released). */
	private static boolean counted;
	private static @Nullable CompletableFuture<TextureContents> preloaded;
	/** The resource packs the preload read from; a reload since then makes it stale. */
	private static List<PackResources> preloadedFrom = List.of();

	private Backdrop() {
	}

	/**
	 * The part of the artwork shown in a {@code w}×{@code h} window, as {u, v, width, height} in artwork
	 * pixels: the larger scale factor fills the window and the other axis is cropped evenly.
	 */
	static float[] cover(int w, int h) {
		return cover(w, h, new float[4]);
	}

	/** {@link #cover(int, int)} into {@code into}, which is returned. */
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
		if (veil <= MENU) {
			// The main menu: the picture as it is in every theme (a light theme lightens its buttons and cards, not the picture);
			// its text reads in light ink (inkOnArt).
			paintArtwork(c, widthGui, heightGui, veil, 0.0F, shade());
		} else if (Palette.light()) {
			// A page whose text is drawn straight on the picture: a light theme washes it in its cream for its dark text.
			float wash = Math.min(0.85F, veil + 0.55F);
			paintArtwork(c, widthGui, heightGui, wash, wash, Palette.BACKGROUND_TOP);
		} else {
			paintArtwork(c, widthGui, heightGui, veil, veil, Palette.BACKGROUND_TOP);
		}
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
		// Appearance > Menu background: Flint Live (its still from disk until the scene is built), the season, or the classic
		// artwork. The Old UI's title background (ui.look background "old") reads as Classic (LiveBackdrop.pick) and shows 1.0.8's
		// per-launch wallpaper (MenuWallpaper) in place of the artwork.
		com.flintclient.client.control.model.MenuBackground pick = com.flintclient.client.backdrop.LiveBackdrop.pick();
		if (pick == com.flintclient.client.control.model.MenuBackground.LIVE) {
			if (!com.flintclient.client.backdrop.LiveBackdrop.paint(c, c.px(widthGui + 1), c.px(heightGui + 1), veil, colour)) {
				// Too small to draw Live: the theme's flat colour, never the artwork, so nothing else shows while Live is the pick.
				c.fill(0, 0, c.px(widthGui + 1), c.px(heightGui + 1), Palette.withAlpha(Palette.BACKGROUND_TOP, 1.0F));
			}
			return;
		} else {
			com.flintclient.client.backdrop.LiveBackdrop.rest();
		}
		// Winter picked, or the Old UI's background, as 1.0.8 did while a season is on (until January 1): the season's turning
		// Village is the only background (the artwork and the wallpaper wait). After the event the Old UI shows its wallpaper.
		if ((pick == com.flintclient.client.control.model.MenuBackground.WINTER || com.flintclient.client.control.LookChoice.isOld(com.flintclient.client.control.LookChoice.Part.BACKGROUND))
			&& com.flintclient.client.season.SeasonScene.paintBackdrop(c, c.px(widthGui + 1), c.px(heightGui + 1), veil, colour)) {
			return;
		}
		// The Old UI's wallpaper for this launch (1.0.8's look), when there is one; the artwork otherwise.
		if (MenuWallpaper.paint(c, c.px(widthGui + 1), c.px(heightGui + 1), wallpaperVeil, colour)) {
			return;
		}
		if (released) {
			restore();
		}
		if (!counted) {
			// The blit below loads the texture if restore didn't put it in place.
			counted = true;
			GpuResourceTracker.get().register(GpuResourceTracker.Kind.BACKDROP, ARTWORK_BYTES);
		}
		// One unit past each edge: a screen's size in units is the window's rounded down (1080 px at 2.75 px a unit is 392
		// units, 1078 px), and the strip left over showed the clear colour (Mojang's red after the loading screen on 1.21.1).
		int w = c.px(widthGui + 1);
		int h = c.px(heightGui + 1);
		float[] crop = cover(w, h, CROP);
		c.frame().graphics().blit(RenderPipelines.GUI_TEXTURED, ARTWORK, 0, 0, crop[0], crop[1], w, h,
			Math.round(crop[2]), Math.round(crop[3]), ARTWORK_W, ARTWORK_H, c.tint(0xFFFFFFFF));
		c.fill(0, 0, w, h, Palette.withAlpha(colour, veil));
	}

	/** The artwork behind a window ({@link #windowVeil}): the picture in view, the window's panels carrying its text. */
	public static void paintBehindWindow(Canvas c, int widthGui, int heightGui) {
		float veil = windowVeil(Palette.light());
		paintArtwork(c, widthGui, heightGui, veil, veil, shade());
	}

	/**
	 * The veil over the artwork behind a window (the Right Shift menu, Cosmetics, Library, Friends opened from the title screen).
	 * Their text sits on the window's own panels, so the picture stays in view, dimmed a little in the dark in every theme (a
	 * light theme's cream wash over the picture made it look washed out and blurry: owner round 5). Pure.
	 */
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

	/** Frees the artwork's texture (a world was joined); drawing brings it back. Render thread. */
	public static void release() {
		MenuWallpaper.release();
		dropPreload();
		Minecraft.getInstance().getTextureManager().release(ARTWORK);
		released = true;
		if (counted) {
			counted = false;
			GpuResourceTracker.get().release(GpuResourceTracker.Kind.BACKDROP, ARTWORK_BYTES);
		}
	}

	/** Starts decoding the released artwork on a worker thread (a world was left), for the next menu frame. */
	public static void preload() {
		MenuWallpaper.preload();
		// Flint Live (the default) and the Old UI's wallpaper never draw the artwork, so it isn't decoded then.
		if (!released || preloaded != null || com.flintclient.client.backdrop.LiveBackdrop.on() || MenuWallpaper.active()) {
			return;
		}
		ResourceManager resources = Minecraft.getInstance().getResourceManager();
		preloadedFrom = resources.listPacks().toList();
		preloaded = CompletableFuture.supplyAsync(() -> {
			try {
				return TextureContents.load(resources, ARTWORK);
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}, Util.backgroundExecutor());
	}

	/**
	 * Puts the preloaded artwork in place, as {@code TextureManager.getTexture} would have loaded it (same
	 * contents, same texture class and sampler). Anything else (not decoded yet, failed, or resource packs
	 * reloaded since) leaves the id unregistered, so the draw loads it synchronously as before.
	 */
	private static void restore() {
		released = false;
		CompletableFuture<TextureContents> pending = preloaded;
		List<PackResources> from = preloadedFrom;
		preloaded = null;
		preloadedFrom = List.of();
		if (pending == null) {
			return;
		}
		if (!pending.isDone() || pending.isCompletedExceptionally()) {
			pending.thenAccept(TextureContents::close);
			return;
		}
		TextureContents contents = pending.join();
		Minecraft minecraft = Minecraft.getInstance();
		if (!samePacks(from, minecraft.getResourceManager().listPacks().toList())) {
			contents.close();
			return;
		}
		SimpleTexture texture = new SimpleTexture(ARTWORK);
		texture.apply(contents);
		com.flintclient.client.compat.Textures.register(ARTWORK, texture);
	}

	private static void dropPreload() {
		if (preloaded != null) {
			preloaded.thenAccept(TextureContents::close);
			preloaded = null;
			preloadedFrom = List.of();
		}
	}

	/**
	 * A reload opens resource and server packs again (only the unchanging built-in ones are reused), so
	 * the same instances in the same order mean the same resources.
	 */
	private static boolean samePacks(List<PackResources> a, List<PackResources> b) {
		if (a.size() != b.size()) {
			return false;
		}
		for (int i = 0; i < a.size(); i++) {
			if (a.get(i) != b.get(i)) {
				return false;
			}
		}
		return true;
	}
}

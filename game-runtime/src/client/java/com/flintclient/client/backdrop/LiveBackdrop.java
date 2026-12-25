package com.flintclient.client.backdrop;

import com.flintclient.client.FlintLog;
import com.flintclient.client.backdrop.live.LivePano;
import com.flintclient.client.backdrop.live.LiveShots;
import com.flintclient.client.backdrop.live.LiveTextureJar;
import com.flintclient.client.backdrop.live.LiveTextures;
import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.control.model.MenuBackground;
import com.flintclient.client.platform.Services;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Palette;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.jspecify.annotations.Nullable;

/**
 * Flint Live, the menu background: a 3D place built of Minecraft blocks that holds still while a menu is open and glides to
 * another view when the menu changes (Singleplayer by the cabin, Multiplayer from the jetty, Settings at the workbench, the
 * Store at the stall, a join looking up at the sky). At rest it is one picture drawn once per frame, the same cost as any
 * wallpaper; the drawing itself happens on low-priority workers ({@link LiveEngine}) only after a click or a resize.
 *
 * <p>Its blocks wear Minecraft {@value LiveTextureJar#PINNED}'s textures when a copy is at hand (the launcher's installed one or
 * Flint's own cache), else the running game's own. Only when the game's own art doesn't cover the scene (a texture it lacks
 * or has only in the old set, a model the scene builds from boxes, the old pre-tinted water: decided from the scene, never
 * from a version number) is the pinned jar fetched, once per start in the background from Mojang's version manifest (SHA1
 * checked, {@link LiveTextureJar}); the full picture then takes over at the next menu opening, never mid-glide. Nothing of
 * Mojang's is shipped in Flint. QA: {@code -Dflint.live.textures=<jar>}, {@code -Dflint.live.installed=off} (ignore the
 * launcher's copies), {@code -Dflint.live.fetch=off}, {@code -Dflint.live.cache=<dir>}. Platform-free: it draws through the
 * platform classes, like the season's village.
 */
public final class LiveBackdrop {
	/** A moving frame fades in over this (the still under it), and out into the sharp still when the camera lands. */
	private static final long BLEND_IN = 70_000_000L;
	private static final long BLEND_OUT = 160_000_000L;

	private static @Nullable Path configDir;
	private static @Nullable LiveEngine engine;
	private static boolean engineTried;

	private static @Nullable Texture still;
	private static int stillTexW;
	private static int stillTexH;
	private static int stillW;
	private static int stillH;
	/** Where the shown still looks from (the motion fades out only onto the still of where the camera came to rest). */
	private static LiveShots.@Nullable Spot stillSpot;
	private static @Nullable Texture motion;
	private static int motionTexW;
	private static int motionTexH;
	private static int motionW;
	private static int motionH;
	/** The moving frame is shown over the still: since when (fading in), and since when it is fading out (0: not). */
	private static boolean motionShown;
	private static long motionSince;
	private static long landedSince;
	/**
	 * How much of the moving frame showed last frame (0..1), and how much showed when the camera landed: a click while it fades
	 * out (or a landing while it fades in) carries on from there instead of jumping (owner 12-21: fast clicks glitched).
	 */
	private static float motionAlpha;
	private static float landedFrom = 1;
	private static int textureSerial;
	/** Live fades in over what was shown before it, and a new still over the one it replaces, over this. */
	private static final long FADE = 250_000_000L;
	/** Live fades in only over a picture the menu showed this recently (not after a world, where nothing showed). */
	private static final long UNDERLAY_RECENT = 200_000_000L;
	/** The still a new one fades in over (kept, and reused for the next new one), its size, and since when (0: none). */
	private static @Nullable Texture prevStill;
	private static int prevTexW;
	private static int prevTexH;
	private static int prevW;
	private static int prevH;
	private static long swapSince;
	/** How long the current swap fades: FADE for a new place or size, about a drift step for the drifting deck's next still. */
	private static long swapFade = FADE;
	/**
	 * A drift still fades into the next over the whole step, so the deck never holds between steps (one arriving a little
	 * early takes over from a blend all but done).
	 */
	private static final long DRIFT_FADE = LiveEngine.DRIFT_STEP_NS;
	/** Since when Live shows (0: it doesn't), whether it fades in over the caller's picture, and that fade for paintFading. */
	private static long shownSince;
	private static boolean fadeFromUnderlay;
	private static boolean fadePending;
	private static float fadeAlpha;
	private static float fadeVeil;
	private static int fadeColour;
	/** Whether Live drew this frame, and when the menu last showed its own picture instead (see paintFading). */
	private static boolean drewLive;
	private static long underlayAt;

	/** The source the engine draws with ("game": the running game's own textures, the fallback). */
	private static String engineKey = "";
	/** The full textures, fetched in the background this start (null until then). */
	private static volatile @Nullable Source ready;
	private static boolean fetchStarted;
	/** The scene in the fetched textures, built on low-priority workers while the fallback shows, and its first still. */
	private static @Nullable LiveEngine next;
	private static LiveEngine.@Nullable Frame nextStill;
	/** When a menu last drew Flint Live (0: not since the start or since the menus closed): a gap means a menu opened. */
	private static long lastPaint;
	/** The window size the stills are built at (settled across a burst of resizes). */
	private static final LiveResize RESIZE = new LiveResize();

	// ------------------------------------------------------------------------- the title's turning view (LivePano)
	/** How far the title has turned, by the clock (see LiveTurn). */
	private static final LiveTurn TURN = new LiveTurn();
	/** The turned view's quads, built again each frame the angle moves (reused arrays, no allocation). */
	private static final LivePano.Mesh MESH = new LivePano.Mesh();
	/** The mesh's quads by strip of each face (the faces go onto the GPU in strips). */
	private static final LivePano.Strips STRIPS = new LivePano.Strips();
	/**
	 * The four faces on the GPU in {@link LivePano#STRIPS} strips each (null: none yet) and their size; the next size's while it
	 * uploads (one strip a frame, a few MB: no frame stalls, even for 4K faces).
	 */
	private static final @Nullable Texture[] pano = new Texture[4 * LivePano.STRIPS];
	private static int panoN;
	private static final @Nullable Texture[] panoNext = new Texture[4 * LivePano.STRIPS];
	private static LiveEngine.@Nullable Pano panoPending;
	private static int panoPendingAt;
	/** One strip's pixels on their way up (reused: no new array a frame). */
	private static int[] stripBuffer = new int[0];
	/** The turned view shows over the title's still: since when (its fade in), and since when it fades out (0: not). */
	private static boolean panoOn;
	private static long panoSince;
	private static long panoOutSince;
	/** How much of it shows this frame (0..1), and whether a glide left the title under it (the angle goes back to 0 after). */
	private static float panoAlpha;
	private static boolean panoLeft;
	/** The still's lens falloff over the turned view (its faces are drawn without it): black at its opacity, stretched. */
	private static @Nullable Texture vignette;
	private static final int VIGNETTE = 128;
	/** Whether the title may turn (read once a frame): Animations on, not reduced, the game's Panorama Speed above 0. */
	private static boolean turnAllowed;
	private static double turnSpeed = 1;
	private static boolean panoLogged;

	private LiveBackdrop() {
	}

	/** Remembers where Flint keeps its files, and starts building when Flint Live is the pick. Flint's start. */
	public static void start(Path config) {
		configDir = config;
		if (on()) {
			engine();
		}
	}

	/** Whether Flint Live is the menu background (the setting, or {@code -Dflint.menu.background=live|winter|classic}). */
	public static boolean on() {
		return pick() == MenuBackground.LIVE;
	}

	/** The menu background picked: the setting, unless a launch names one. */
	public static MenuBackground pick() {
		String forced = System.getProperty("flint.menu.background", "").trim().toLowerCase(Locale.ROOT);
		switch (forced) {
			case "live":
				return MenuBackground.LIVE;
			case "winter":
				return MenuBackground.WINTER;
			case "classic":
				return MenuBackground.CLASSIC;
			default:
				break;
		}
		// The Old UI's title background (1.0.8's wallpapers): Flint Live is never built and Minecraft's own menus keep their own
		// background, as in 1.0.8; Flint's screens draw the wallpaper where Classic draws the artwork (Backdrop).
		if (com.flintclient.client.control.LookChoice.isOld(com.flintclient.client.control.LookChoice.Part.BACKGROUND)) {
			return MenuBackground.CLASSIC;
		}
		try {
			// Winter after January 1 reads as Flint Live (the option is gone then).
			return GameOptions.MENU_BACKGROUND.offeredOr(ControlState.settings().game(GameOptions.MENU_BACKGROUND));
		} catch (RuntimeException | LinkageError e) {
			return GameOptions.MENU_BACKGROUND.defaultValue();
		}
	}

	/**
	 * A button's click (the move starts at once, before the next screen opens): {@code "title"}, {@code "singleplayer"},
	 * {@code "multiplayer"}, {@code "settings"}, {@code "store"}, {@code "join"}, or {@code "back"} (the title). Render thread.
	 */
	public static void onNavigate(String target) {
		LiveEngine e = engine;
		LiveShots.Spot spot = spotOf(target);
		if (e != null && spot != null) {
			// From where the title's view has turned to (it freezes there at the next frame, under the glide).
			e.navigate(spot, System.nanoTime(), turned());
		}
	}

	/** How far the shown title view is turned (0 when the turned view isn't showing). */
	private static double turned() {
		return panoOn && panoAlpha > 0 ? TURN.theta() : 0;
	}

	/**
	 * Draws Flint Live over w × h pixels, veiled by {@code colour} at {@code veil}: until its first still is ready, and when it
	 * is off, the theme's flat backdrop or its last still (see {@link LiveShowing}), never the old menu artwork. False only
	 * when Live isn't the pick (or the area is too small): the caller draws its own background then. Render thread.
	 */
	public static boolean paint(Canvas c, int wPx, int hPx, float veil, int colour) {
		fadePending = false;
		if (!on() || wPx < 16 || hPx < 16) {
			return false;
		}
		// One size for Flint's screens and Minecraft's (they round the window to their own units differently): the window's.
		int winW = windowWidth();
		int winH = windowHeight();
		if (winW >= 16 && winH >= 16 && winW <= wPx + 8 && winH <= hPx + 8 && winW >= wPx * 0.9F && winH >= hPx * 0.9F) {
			wPx = winW;
			hPx = winH;
		}
		long now = System.nanoTime();
		if (connected()) {
			// In a world or on a server (a server's transfer between worlds shows Minecraft's screens with no world): nothing is
			// built, moved or read. The picture already in memory, as it is, or the caller's own background.
			LiveEngine e = engine;
			if (e != null) {
				e.halt();
			}
			LiveEngine n = next;
			if (n != null) {
				n.halt();
			}
			if (still == null) {
				// No still in memory yet: the theme's flat backdrop, never the old menu artwork.
				paintCalm(c, wPx, hPx, veil, colour, null, 0, 0);
				drewLive = true;
				return true;
			}
			cutToStill();
			drawLive(c, wPx, hPx, veil, colour, now, 1.0F);
			drewLive = true;
			noteScreen();
			return true;
		}
		LiveEngine e = engine();
		if (e == null || e.failed()) {
			// Live turned itself off (a slow machine) or couldn't build: its last still from disk, still, else the flat backdrop.
			return paintResting(c, wPx, hPx, veil, colour);
		}
		if (now - cloudsCheckedAt > 10_000_000_000L) {
			cloudsCheckedAt = now;
			if (e.clouds != LiveEngine.snowing()) {
				// The season's snow ended (January 1) or began: the scene is built again with its sky; the flat backdrop meanwhile.
				rest();
				paintCalm(c, wPx, hPx, veil, colour, null, 0, 0);
				underlayAt = now;
				drewLive = true;
				return true;
			}
		}
		// The menu's place follows the screen (a button may already have started the move).
		LiveShots.@Nullable Spot place = spotOf(Services.menuPlace());
		boolean opened = lastPaint == 0 || now - lastPaint > 500_000_000L;
		lastPaint = now;
		// The size the stills are built at follows the window once it has held (F11 sends several sizes in a row); the shown
		// picture covers the window meanwhile, from the very first frame after the resize (owner 12-21: F11 glitched).
		RESIZE.offer(wPx, hPx, now, still == null && !(motionShown && motion != null));
		int buildW = RESIZE.w();
		int buildH = RESIZE.h();
		e = upgrade(e, buildW, buildH, place, now, opened);
		e.size(buildW, buildH);
		if (place != null) {
			e.navigate(place, now, turned());
		}
		if (e.held() && still != null) {
			// A world loads or a server connects: no glide, the still in memory at once.
			cutToStill();
		}
		if (still == null) {
			showThumb(place != null ? place : e.target());
			// The first menu of a launch or after a world: the still of where the menu is (TITLE's if that one isn't kept),
			// read from disk off the render thread, while the scene builds or the engine draws its own.
			e.askCold(place != null ? place : e.target(), buildW, buildH);
		}
		take(e, place, buildW, buildH, now);
		updatePano(e, now);
		boolean ready = still != null || motionShown && motion != null;
		e.nothingShown = !ready;
		LiveShowing.Picture showing = LiveShowing.of(false, ready, ready && fadingIn(now, veil, colour));
		if (showing == LiveShowing.Picture.FLAT) {
			// The first menu of a launch before any picture of Live (none kept on disk, the scene still being built): the game's
			// own panorama turning, else the theme's flat backdrop, never the old menu artwork; Live fades in over it once ready.
			shownSince = 0;
			paintUnder(c, wPx, hPx, veil, colour, now);
			underlayAt = now;
			drewLive = true;
			return true;
		}
		fadeW = wPx;
		fadeH = hPx;
		if (showing == LiveShowing.Picture.FADE_IN_OVER_FLAT) {
			// Fading in over what showed a moment ago (the game's panorama or the flat backdrop): that, then Live over it.
			fadePending = false;
			paintUnder(c, wPx, hPx, veil, colour, now);
			drawLive(c, wPx, hPx, veil, colour, now, fadeAlpha);
			drewLive = true;
			noteScreen();
			return true;
		}
		if (LiveFallback.asked()) {
			// Live shows by itself: the game's panorama behind its first picture is let go.
			LiveFallback.release();
		}
		drawLive(c, wPx, hPx, veil, colour, now, 1.0F);
		drewLive = true;
		noteScreen();
		return true;
	}

	/** The resting still (Live off): its texture once read and uploaded, its picture's size and the texture's, since when it shows. */
	private static @Nullable Texture resting;
	private static int restingW;
	private static int restingH;
	private static int restingTexW;
	private static int restingTexH;
	private static long restingSince;
	/** The resting still being read from disk off the render thread (null: not asked, or taken). */
	private static java.util.concurrent.@Nullable CompletableFuture<LiveRestingStill.@Nullable Picture> restingRead;
	/** Read once a session (a slow machine's cache doesn't change under it): no still then means the flat backdrop. */
	private static boolean restingTried;

	/**
	 * Live is off: the last still of the title's place kept on disk, drawn as it is (nothing moves, nothing is built, one blit),
	 * under the same veil and soft falls as Live; until it is read, and when there is none, the theme's flat backdrop. Never
	 * the old menu artwork. Always true (drawn). Render thread.
	 */
	private static boolean paintResting(Canvas c, int wPx, int hPx, float veil, int colour) {
		if (!restingTried) {
			restingTried = true;
			Path config = configDir;
			Path dir = (config != null ? config : Path.of("config")).resolve("flint").resolve("live-background");
			java.util.concurrent.CompletableFuture<LiveRestingStill.@Nullable Picture> f = new java.util.concurrent.CompletableFuture<>();
			restingRead = f;
			Thread t = new Thread(() -> {
				LiveRestingStill.Picture p = null;
				try {
					p = LiveRestingStill.read(dir, wPx, hPx);
				} catch (RuntimeException | LinkageError ex) {
					// The game's panorama or the flat backdrop.
				}
				if (p == null) {
					// No still kept (a slow machine's first launch): the game's own panorama, never an empty menu.
					LiveFallback.request();
				}
				f.complete(p);
			}, "Flint live resting still");
			t.setDaemon(true);
			t.setPriority(com.flintclient.client.perf.ThreadPriority.BACKGROUND);
			t.start();
		}
		java.util.concurrent.CompletableFuture<LiveRestingStill.@Nullable Picture> pending = restingRead;
		if (pending != null && pending.isDone()) {
			restingRead = null;
			LiveRestingStill.Picture p = pending.getNow(null);
			if (p != null) {
				resting = Texture.upload("live/resting-" + (++textureSerial), p.w(), p.h(), p.argb(), true);
				restingW = p.w();
				restingH = p.h();
				restingTexW = p.w();
				restingTexH = p.h();
				// Read before the menu's first frame: shown at once; later, it fades in over what showed (250 ms).
				restingSince = restingPainted ? System.nanoTime() : 1;
				FlintLog.LOGGER.info("Flint: live background is off; its last still ({}x{}) shows instead", p.w(), p.h());
			} else {
				FlintLog.LOGGER.info("Flint: live background is off and has no still yet; the game's panorama or the flat backdrop shows");
			}
		}
		restingPainted = true;
		long now = System.nanoTime();
		Texture r = resting;
		float k = r == null ? 0 : restingSince <= 1 ? 1 : Math.min(1, (now - restingSince) / (float) FADE);
		if (k < 1) {
			paintUnder(c, wPx, hPx, veil, colour, now);
		}
		if (r != null && k > 0) {
			int base = (int) ((c.tint(0xFFFFFFFF) >>> 24) * k);
			blitCover(c, r, restingTexW, restingTexH, restingW, restingH, wPx, hPx, base);
			paintVeil(c, wPx, hPx, veil, colour, base / 255F);
		}
		drewLive = true;
		return true;
	}

	/** Whether the resting still's menu has drawn a frame yet (a still read after that fades in). */
	private static boolean restingPainted;

	/**
	 * What shows under Live while it has no picture yet: the game's own title panorama turning ({@link LiveFallback}, on a first
	 * launch whose scene isn't built yet), else the theme's flat backdrop; Live's veil and soft falls over it. Render thread.
	 */
	private static void paintUnder(Canvas c, int wPx, int hPx, float veil, int colour, long now) {
		int base = c.tint(0xFFFFFFFF) >>> 24;
		c.fill(0, 0, wPx, hPx, Palette.withAlpha(colour | 0xFF000000, base / 255F));
		boolean turn;
		double speed;
		try {
			speed = com.flintclient.client.compat.LivePanoGpu.panoramaSpeed();
			turn = speed > 0 && !ControlState.settings().instantMotion(Services.reducedMotion());
		} catch (RuntimeException | LinkageError ex) {
			speed = 0;
			turn = false;
		}
		LiveFallback.draw(c, wPx, hPx, base, now, turn, speed);
		paintVeil(c, wPx, hPx, veil, colour, base / 255F);
	}

	/** Live's veil ({@code colour} at {@code veil}) and its soft falls at the top and the bottom, at {@code opacity}. */
	private static void paintVeil(Canvas c, int wPx, int hPx, float veil, int colour, float opacity) {
		if (veil > 0.0F) {
			c.fill(0, 0, wPx, hPx, Palette.withAlpha(colour, veil * opacity));
		}
		c.gradient(0, 0, wPx, hPx / 5, (int) (0x4D * opacity) << 24, 0x00000000);
		c.gradient(0, hPx * 3 / 4, wPx, hPx, 0x00000000, (int) (0x59 * opacity) << 24);
	}

	/**
	 * A picture that doesn't move: {@code picture} ({@code texW × texH}) covering the window, or with none the theme's flat
	 * backdrop ({@code colour}, opaque); then Live's veil and soft falls over it. Render thread.
	 */
	private static void paintCalm(Canvas c, int wPx, int hPx, float veil, int colour, @Nullable Texture picture, int texW,
		int texH) {
		int base = c.tint(0xFFFFFFFF) >>> 24;
		if (picture != null) {
			blitCover(c, picture, texW, texH, texW, texH, wPx, hPx, base);
		} else {
			c.fill(0, 0, wPx, hPx, Palette.withAlpha(colour | 0xFF000000, base / 255F));
		}
		if (veil > 0.0F) {
			c.fill(0, 0, wPx, hPx, Palette.withAlpha(colour, veil * (base / 255F)));
		}
		// The same soft falls as Live, for the bar and the footer on it.
		c.gradient(0, 0, wPx, hPx / 5, (int) (0x4D * (base / 255F)) << 24, 0x00000000);
		c.gradient(0, hPx * 3 / 4, wPx, hPx, 0x00000000, (int) (0x59 * (base / 255F)) << 24);
	}

	/** Frees the resting still (a world joined, or Live is no longer the pick); it is read again the next time it shows. */
	private static void releaseResting() {
		Texture r = resting;
		resting = null;
		restingTried = false;
		restingRead = null;
		restingPainted = false;
		if (r != null) {
			r.release();
		}
	}

	/** The moving picture goes at once (no blend): the still in memory shows alone. Render thread. */
	private static void cutToStill() {
		motionShown = false;
		landedSince = 0;
	}

	private static long cloudsCheckedAt;
	/** The size Live was last asked to draw at (the window's): a fade drawn after the caller's own picture uses it too. */
	private static int fadeW;
	private static int fadeH;
	/** The screen Live last drew on (null: none since the pictures went), for the one log line a screen. */
	private static @Nullable String paintedOn;

	/** Logs once a screen: Live drew on it (the first draw on a new screen, or after the pictures went). Render thread. */
	private static void noteScreen() {
		String name;
		try {
			name = Services.screenName();
		} catch (RuntimeException | LinkageError e) {
			return;
		}
		if (!name.equals(paintedOn)) {
			paintedOn = name;
			FlintLog.LOGGER.info("Flint: live painted on {}", name.isEmpty() ? "no screen" : name);
		}
	}

	/** Whether a world or a server is there (Live builds, moves and reads nothing then). */
	private static boolean connected() {
		try {
			return Services.connected();
		} catch (RuntimeException | LinkageError e) {
			return false;
		}
	}

	private static int windowWidth() {
		try {
			return com.flintclient.client.platform.HudData.windowWidth();
		} catch (RuntimeException | LinkageError e) {
			return 0;
		}
	}

	private static int windowHeight() {
		try {
			return com.flintclient.client.platform.HudData.windowHeight();
		} catch (RuntimeException | LinkageError e) {
			return 0;
		}
	}

	/** Live's pictures (the still, a still it is replacing, the moving frame), the veil and the soft falls, at {@code alpha}. */
	private static void drawLive(Canvas c, int wPx, int hPx, float veil, int colour, long now, float alpha) {
		int base = (int) ((c.tint(0xFFFFFFFF) >>> 24) * alpha);
		Texture s = still;
		Texture m = motion;
		if (s != null) {
			// A new still (another size or place) fades in over the one it replaces.
			float k = 1;
			Texture p = prevStill;
			if (p != null && swapSince != 0) {
				k = Math.min(1, (now - swapSince) / (float) swapFade);
				if (k < 1) {
					blitCover(c, p, prevTexW, prevTexH, prevW, prevH, wPx, hPx, base);
				}
			}
			blitCover(c, s, stillTexW, stillTexH, stillW, stillH, wPx, hPx, (int) (base * k));
		}
		// The title's turning view over its still (the same view at 0 degrees: it fades in over it with no shift).
		float turnedShare = s != null ? panoAlpha : 0;
		if (turnedShare > 0) {
			drawPano(c, wPx, hPx, (int) (base * turnedShare));
		}
		if (!motionShown || m == null) {
			motionAlpha = 0;
		} else {
			float a = 1;
			if (landedSince != 0) {
				a = landedFrom * (1 - Math.min(1, (now - landedSince) / (float) BLEND_OUT));
				if (a <= 0) {
					motionShown = false;
					landedSince = 0;
				}
			} else if (s != null) {
				a = Math.min(1, Math.max(0, (now - motionSince) / (float) BLEND_IN));
			}
			motionAlpha = Math.max(0, a);
			if (a > 0) {
				blitCover(c, m, motionTexW, motionTexH, motionW, motionH, wPx, hPx, (int) (base * a));
			}
		}
		// The touches are pieces of the still: they fade out as the turning view fades in over it.
		LiveTouches.draw(c, s, stillTexW, stillTexH, stillW, stillH, stillSpot, motionShown || turnedShare >= 1 || prevStill != null && swapSince != 0 && swapFade == FADE && now - swapSince < FADE, wPx, hPx, now, alpha * (1 - turnedShare));
		if (veil > 0.0F) {
			c.fill(0, 0, wPx, hPx, Palette.withAlpha(colour, veil * alpha));
		}
		// A soft fall at the top and the bottom, for the bar and the footer on it.
		c.gradient(0, 0, wPx, hPx / 5, (int) (0x4D * alpha) << 24, 0x00000000);
		c.gradient(0, hPx * 3 / 4, wPx, hPx, 0x00000000, (int) (0x59 * alpha) << 24);
		// No snowfall over the place (owner 12-21): Flint Live is Flint's own look, the cloud deck drifts on its own.
	}

	/**
	 * The title's turning view, once a frame: takes the faces the workers finished (one face onto the GPU a frame), and decides
	 * whether it shows. It fades in over the title's still once the camera rests there (the same view at 0 degrees, then the
	 * turn eases in); a click freezes it where it looks and the glide leaves from there, the turned view staying under the
	 * moving frame until that covers it; it comes back at 0 degrees after a glide back (or a world). Render thread.
	 */
	private static void updatePano(LiveEngine e, long now) {
		try {
			turnSpeed = com.flintclient.client.compat.LivePanoGpu.panoramaSpeed();
			turnAllowed = turnSpeed > 0 && !com.flintclient.client.control.ControlState.settings().instantMotion(Services.reducedMotion());
		} catch (RuntimeException | LinkageError ex) {
			turnAllowed = false;
		}
		e.wantPano(turnAllowed);
		uploadPano(e);
		// Faces made for a smaller window (the window grew: F11 on a 4K screen) keep turning, scaled, while the engine makes the
		// new size's first (ahead of the still): never a jump back to the approved view, never black; the new set takes over in
		// one step when all of it is up.
		boolean ready = panoN > 0 && pano[pano.length - 1] != null;
		boolean leaving = e.target() != LiveShots.Spot.TITLE || e.moving() || e.held();
		if (panoOn) {
			if (!ready || !turnAllowed && !leaving) {
				// Turned off (Animations, reduced motion, Panorama Speed 0): it fades into the title's still.
				startPanoOut(now);
			} else if (leaving) {
				TURN.freeze();
				panoLeft = true;
				if (motionShown && (motionAlpha >= 1 || landedSince != 0)) {
					// The moving frame covers it now: it goes, unseen.
					panoOn = false;
					panoOutSince = 0;
				} else if (!motionShown && stillSpot != LiveShots.Spot.TITLE) {
					// No glide on this machine (the places cross-fade): it fades into the next place's still.
					startPanoOut(now);
				}
			}
		}
		if (panoOn && panoOutSince != 0 && now - panoOutSince >= FADE) {
			panoOn = false;
			panoOutSince = 0;
		}
		boolean atTitle = !leaving && still != null && stillSpot == LiveShots.Spot.TITLE && !motionShown;
		if ((!panoOn || panoOutSince != 0 && !panoLeft) && ready && turnAllowed && atTitle) {
			if (!panoOn) {
				panoSince = now;
				if (panoLeft) {
					// Back at the title after a glide: from the approved view again.
					TURN.reset();
					panoLeft = false;
				}
			} else {
				// Turned back on while fading out: it fades in again from where it is.
				panoSince = now - (long) (panoAlpha * FADE);
			}
			panoOn = true;
			panoOutSince = 0;
			TURN.resume();
			if (!panoLogged) {
				panoLogged = true;
				FlintLog.LOGGER.info("Flint: live pano turning view shows (faces {}, {} degrees a second)", panoN, LiveTurn.DEG_PER_SEC * turnSpeed);
			}
		}
		if (!panoOn) {
			panoAlpha = 0;
		} else if (panoOutSince != 0) {
			panoAlpha = Math.max(0, 1 - (now - panoOutSince) / (float) FADE);
		} else {
			panoAlpha = Math.min(1, (now - panoSince) / (float) FADE);
		}
		TURN.advance(now, panoOn && panoOutSince == 0 && !leaving && turnAllowed, turnSpeed);
		e.panoShowing = panoOn && panoAlpha >= 1;
	}

	private static void startPanoOut(long now) {
		if (panoOutSince == 0) {
			// From how much of it shows (a fade in cut short fades out from there).
			panoOutSince = now - (long) ((1 - panoAlpha) * FADE);
		}
	}

	/**
	 * One strip of a face of a new set onto the GPU a frame (a few MB: no frame stalls); the set replaces the shown one in one
	 * step, at the same angle, when all its strips are up.
	 */
	private static void uploadPano(LiveEngine e) {
		LiveEngine.Pano p = e.takePano();
		if (p != null) {
			releaseTextures(panoNext);
			panoPending = p;
			panoPendingAt = 0;
		}
		LiveEngine.Pano q = panoPending;
		if (q == null) {
			return;
		}
		int at = panoPendingAt;
		int k = at / LivePano.STRIPS;
		int s = at % LivePano.STRIPS;
		int top = LivePano.stripTop(q.n, s);
		int rows = LivePano.stripBottom(q.n, s) - top;
		if (stripBuffer.length < q.w * rows) {
			stripBuffer = new int[q.w * rows];
		}
		System.arraycopy(q.faces[k], top * q.w, stripBuffer, 0, q.w * rows);
		panoNext[at] = Texture.uploadFixed("live/pano-" + (++textureSerial) + "-f" + k + "-s" + s, q.w, rows, stripBuffer, true);
		if (s == LivePano.STRIPS - 1) {
			q.faces[k] = new int[0];
		}
		panoPendingAt = at + 1;
		if (panoPendingAt == panoNext.length) {
			stripBuffer = new int[0];
			releaseTextures(pano);
			for (int i = 0; i < pano.length; i++) {
				pano[i] = panoNext[i];
				panoNext[i] = null;
			}
			panoN = q.n;
			panoPending = null;
			if (vignette == null) {
				vignette = Texture.upload("live/pano-vignette", VIGNETTE, VIGNETTE, LivePano.vignetteTexture(VIGNETTE, 0.12F), true);
			}
			FlintLog.LOGGER.info("Flint: live pano faces {}x{} on the GPU", q.w, q.h);
		}
	}

	private static void releaseTextures(@Nullable Texture[] set) {
		for (int i = 0; i < set.length; i++) {
			Texture t = set[i];
			set[i] = null;
			if (t != null) {
				t.release();
			}
		}
	}

	/** The turned view over the w × h pixels at {@code alpha} (0..255): the faces' quads, then the still's lens falloff. */
	private static void drawPano(Canvas c, int wPx, int hPx, int alpha) {
		if (alpha <= 0 || panoN <= 0) {
			return;
		}
		if (!MESH.same(TURN.theta(), wPx, hPx, panoN)) {
			MESH.build(TURN.theta(), wPx, hPx, panoN);
			STRIPS.split(MESH, panoN);
		}
		int tint = Math.min(255, alpha) << 24 | 0xFFFFFF;
		for (int i = 0; i < pano.length; i++) {
			Texture t = pano[i];
			if (t != null && STRIPS.quads[i] > 0) {
				c.frame().quads(t, STRIPS.xy[i], STRIPS.uv[i], STRIPS.quads[i], tint);
			}
		}
		Texture v = vignette;
		if (v != null) {
			c.frame().blit(v, 0, 0, 0, 0, wPx, hPx, VIGNETTE, VIGNETTE, VIGNETTE, VIGNETTE, tint);
		}
	}

	/**
	 * The first frame of the title after a world, before its still is read from disk: the small copy of the title's view kept
	 * through the world ({@link LiveThumb}), scaled up; the sharp still crossfades in over it when it is ready. Only at the
	 * title (another place's copy would be the wrong view). Render thread.
	 */
	private static void showThumb(LiveShots.@Nullable Spot at) {
		if (at != LiveShots.Spot.TITLE || still != null) {
			return;
		}
		LiveThumb.Picture p = LiveThumb.take();
		if (p == null) {
			return;
		}
		still = Texture.upload("live/thumb-" + (++textureSerial), p.w(), p.h(), p.px(), true);
		stillTexW = p.w();
		stillTexH = p.h();
		stillW = p.w();
		stillH = p.h();
		stillSpot = LiveShots.Spot.TITLE;
		FlintLog.LOGGER.info("Flint: live title copy ({}x{}) on the first frame after a world", p.w(), p.h());
	}

	/** The turning view's pictures go (a world, another background): the next title starts from the approved view again. */
	private static void releasePano() {
		releaseTextures(pano);
		releaseTextures(panoNext);
		panoN = 0;
		panoPending = null;
		panoOn = false;
		panoOutSince = 0;
		panoAlpha = 0;
		panoLeft = false;
		TURN.reset();
		Texture v = vignette;
		vignette = null;
		if (v != null) {
			v.release();
		}
	}

	/**
	 * The {@code srcW × srcH} picture at the top left of a {@code texW × texH} texture over the w × h pixels, scaled to cover
	 * them and centred (its aspect kept, the overflow cropped, never stretched: a still of the old size, after a resize, until
	 * the new size's arrives), at {@code alpha} (0..255).
	 */
	private static void blitCover(Canvas c, Texture t, int texW, int texH, int srcW, int srcH, int wPx, int hPx, int alpha) {
		if (alpha <= 0 || srcW <= 0 || srcH <= 0) {
			return;
		}
		float scale = Math.max(wPx / (float) srcW, hPx / (float) srcH);
		int sw = Math.min(srcW, Math.round(wPx / scale));
		int sh = Math.min(srcH, Math.round(hPx / scale));
		c.frame().blit(t, 0, 0, (srcW - sw) / 2.0F, (srcH - sh) / 2.0F, wPx, hPx, sw, sh, texW, texH, Math.min(255, alpha) << 24 | 0xFFFFFF);
	}

	/**
	 * Whether Live is fading in this frame (it starts showing while another picture showed a moment ago: the flat backdrop
	 * while the first still got ready). Then paint draws the flat backdrop and Live over it at {@link #fadeAlpha}.
	 */
	private static boolean fadingIn(long now, float veil, int colour) {
		if (shownSince == 0) {
			shownSince = now;
			fadeFromUnderlay = underlayAt != 0 && now - underlayAt < UNDERLAY_RECENT;
		}
		if (!fadeFromUnderlay) {
			return false;
		}
		float a = (now - shownSince) / (float) FADE;
		if (a >= 1) {
			fadeFromUnderlay = false;
			return false;
		}
		fadePending = true;
		fadeAlpha = a;
		fadeVeil = veil;
		fadeColour = colour;
		return true;
	}

	/**
	 * The menus call this each frame right after their background (Live or what shows without it): while Live fades in, it
	 * draws Live over that picture at the fade's alpha (250 ms); otherwise it only notes whether
	 * Live drew. Render thread.
	 */
	public static void paintFading(Canvas c, int wPx, int hPx) {
		if (fadePending) {
			fadePending = false;
			drawLive(c, fadeW > 0 ? fadeW : wPx, fadeH > 0 ? fadeH : hPx, fadeVeil, fadeColour, System.nanoTime(), fadeAlpha);
			noteScreen();
		} else if (!drewLive) {
			underlayAt = System.nanoTime();
		}
		drewLive = false;
	}

	/**
	 * Minecraft's own screens ({@link BehindMinecraft}), after their own background showed where Live wasn't drawn: while Live
	 * fades in, it draws Live over that background at the fade's alpha (the 250 ms Flint's screens have; a list's parts may
	 * draw it again the same frame), and true; otherwise it notes that the screen's own background showed (the next Live fades
	 * in over it), or, right after Live drew, only that it did. Render thread.
	 */
	public static boolean paintOver(Canvas c, int wPx, int hPx) {
		if (drewLive) {
			drewLive = false;
			return false;
		}
		if (fadePending) {
			drawLive(c, fadeW > 0 ? fadeW : wPx, fadeH > 0 ? fadeH : hPx, fadeVeil, fadeColour, System.nanoTime(), fadeAlpha);
			noteScreen();
			return true;
		}
		underlayAt = System.nanoTime();
		return false;
	}

	/** A still for another place or size is coming: the shown one stays as the one it fades in over (not under a moving frame). */
	private static void keepForFade(LiveEngine.Frame f) {
		boolean same = f.spot == stillSpot && f.w == stillW && f.h == stillH;
		if (motionShown) {
			// Under a moving frame a new still takes the old one's place at once, and any fade still under way ends: the picture
			// it was fading from (another place) must not show through as the moving frame fades out on landing (owner 12-21).
			swapSince = 0;
			return;
		}
		// The drifting deck's next still (same place and size) fades in over the step: the clouds move steadily, never tick.
		if (still == null || same && !f.drift) {
			return;
		}
		if (!f.drift && swapFade == FADE && prevStill != null && swapSince != 0
			&& System.nanoTime() - swapSince < FADE / 2) {
			// Another place's still while the last one is under half in (fast clicks on a machine that cross-fades): it takes
			// that one's share and carries on fading in over the same picture, instead of the half-shown one jumping to full.
			return;
		}
		swapFade = same ? DRIFT_FADE : FADE;
		Texture spare = prevStill;
		int spareW = prevTexW;
		int spareH = prevTexH;
		prevStill = still;
		prevTexW = stillTexW;
		prevTexH = stillTexH;
		prevW = stillW;
		prevH = stillH;
		still = spare;
		stillTexW = spare != null ? spareW : 0;
		stillTexH = spare != null ? spareH : 0;
		swapSince = System.nanoTime();
	}

	/** Frees the still kept for a fade; the next picture shown starts afresh (fading in if the flat backdrop just showed). */
	private static void releaseFade() {
		Texture p = prevStill;
		prevStill = null;
		prevTexW = 0;
		prevTexH = 0;
		swapSince = 0;
		shownSince = 0;
		fadeFromUnderlay = false;
		fadePending = false;
		if (p != null) {
			p.release();
		}
	}

	/**
	 * The engine let its scene go (30 s without a Live menu, a build cancelled by a join, or too slow a machine): its pictures
	 * go through {@link #release} and it is forgotten; the next Live menu builds anew (the stills from disk first), unless
	 * the machine proved too slow (its last still or the flat backdrop then, for the session). Render thread.
	 */
	static void dropped(LiveEngine e) {
		if (engine != e) {
			return;
		}
		boolean weak = LiveEngine.weakSession();
		// Too slow a machine: the still on screen stays as its resting picture (no blink to the flat backdrop and back).
		Texture keep = weak && !motionShown ? still : null;
		int keepW = stillW;
		int keepH = stillH;
		int keepTexW = stillTexW;
		int keepTexH = stillTexH;
		if (keep != null) {
			still = null;
		}
		rest();
		if (weak) {
			engineTried = true;
			if (keep != null) {
				resting = keep;
				restingTried = true;
				restingW = keepW;
				restingH = keepH;
				restingTexW = keepTexW;
				restingTexH = keepTexH;
				restingSince = 1;
			}
		}
	}

	/** How sure the still on screen is ({@link LiveStart#NONE} .. {@link LiveStart#ENGINE}): a better one replaces it. */
	private static int shownRank = LiveStart.NONE;

	/** Uploads what the workers finished since the last frame ({@code place} at buildW × buildH is where and what is asked). */
	private static void take(LiveEngine e, LiveShots.@Nullable Spot place, int buildW, int buildH, long now) {
		e.seen(now);
		LiveEngine.Frame m = e.takeMotion();
		if (m != null) {
			if (motion == null || motionTexW < m.w || motionTexH < m.h) {
				Texture old = motion;
				motionTexW = Math.max(m.w, motionTexW);
				motionTexH = Math.max(m.h, motionTexH);
				motion = Texture.upload("live/motion-" + (++textureSerial), motionTexW, motionTexH, new int[motionTexW * motionTexH], true);
				if (old != null) {
					old.release();
				}
			}
			motion.writeTopLeft(m.pixels, m.w, m.h);
			e.giveBack(m.pixels);
			motionW = m.w;
			motionH = m.h;
			if (!motionShown || landedSince != 0) {
				// A click while the last glide was still fading out: the moving frame comes back from how much of it showed,
				// never from nothing (which flashed the still under it for a frame or two).
				motionSince = motionShown ? now - (long) (motionAlpha * BLEND_IN) : now;
				motionShown = true;
				landedSince = 0;
			}
		}
		LiveEngine.Frame f = e.takeStill();
		if (f != null) {
			if (!f.preview) {
				putStill(f);
				shownRank = LiveStart.ENGINE;
			} else if (still == null) {
				// A quick first picture only while nothing shows (a still from disk that came first stays: it is sharper).
				putStill(f);
				shownRank = LiveStart.OTHER_SIZE;
			}
			e.giveBackStill(f);
		}
		if (shownRank < LiveStart.ENGINE) {
			LiveEngine.Frame cold = e.takeCold();
			if (cold != null) {
				LiveShots.Spot at = place != null ? place : e.target();
				int rank = cold.w == buildW && cold.h == buildH && (cold.spot == at || cold.exact) ? LiveStart.OWN_SIZE : LiveStart.OTHER_SIZE;
				if (still == null || LiveStart.replaces(rank, shownRank)) {
					putStill(cold);
					shownRank = rank;
				}
			}
		}
		if (motionShown && landedSince == 0 && !e.moving() && stillSpot == e.target()) {
			// Landed: the moving frame fades into the sharp still of where the camera came to rest (a still that arrives
			// mid-move waits under the motion until then).
			landedSince = now;
			// From how much of it shows now (a glide that landed while still fading in fades out from there, never from full).
			landedFrom = motionAlpha > 0 ? motionAlpha : 1;
		}
	}

	private static void putStill(LiveEngine.Frame f) {
		keepForFade(f);
		if (still == null || stillTexW < f.w || stillTexH < f.h) {
			Texture old = still;
			stillTexW = f.w;
			stillTexH = f.h;
			still = Texture.upload("live/still-" + (++textureSerial), f.w, f.h, new int[f.w * f.h], true);
			if (old != null) {
				old.release();
			}
		}
		still.writeTopLeft(f.pixels, f.w, f.h);
		stillW = f.w;
		stillH = f.h;
		stillSpot = f.spot;
	}

	/** Frees the pictures (the menu isn't drawn: in a world). The scene stays built for the next menu. Render thread. */
	public static void release() {
		Texture s = still;
		Texture m = motion;
		still = null;
		motion = null;
		stillTexW = 0;
		stillTexH = 0;
		motionTexW = 0;
		motionTexH = 0;
		motionShown = false;
		paintedOn = null;
		LiveEngine e = engine;
		if (e != null) {
			// The engine sends its still again, and the next opening reads one from disk again.
			e.stillGone();
			e.coldAgain();
			e.panoGone();
			// A world: a small copy of the title's view is kept through it, for the first frame back (see showThumb).
			if (connected()) {
				LiveThumb.keep(e, RESIZE.w(), RESIZE.h());
			} else {
				LiveThumb.forget();
			}
		}
		// The menus closed: the next menu that draws is a menu opening (where fetched textures may take over).
		lastPaint = 0;
		releaseFade();
		releaseResting();
		releasePano();
		LiveFallback.release();
		shownRank = LiveStart.NONE;
		if (s != null) {
			s.release();
		}
		if (m != null) {
			m.release();
		}
	}

	/**
	 * Another background is the pick: the pictures and the scene go (a switch back builds it again, the stills from disk
	 * first). Cheap when there is nothing to drop; the menus call it each frame they draw another background. Render thread.
	 */
	public static void rest() {
		if (still == null && motion == null && engine == null && !engineTried && resting == null && !LiveFallback.asked()) {
			return;
		}
		release();
		LiveEngine e = engine;
		LiveEngine n = next;
		engine = null;
		next = null;
		nextStill = null;
		engineTried = false;
		if (e != null) {
			e.close();
		}
		if (n != null) {
			n.close();
		}
	}

	private static @Nullable LiveEngine engine() {
		LiveEngine e = engine;
		if (e != null || engineTried) {
			return e;
		}
		engineTried = true;
		try {
			Source source = Source.find();
			e = create(source, true);
			engine = e;
			engineKey = source.key;
		} catch (RuntimeException | LinkageError ex) {
			FlintLog.LOGGER.warn("Flint: the live background couldn't start", ex);
		}
		return e;
	}

	private static LiveEngine create(Source source, boolean first) {
		Path config = configDir;
		Path cache = (config != null ? config : Path.of("config")).resolve("flint").resolve("live-background");
		LiveEngine e = new LiveEngine(cache, source.reader, source.key, argb -> Texture.WRITE_LAYOUT.from(argb), first);
		FlintLog.LOGGER.info("Flint: live background textures from {}", source.key);
		return e;
	}

	/**
	 * The fallback's way to the full textures: once they are fetched, the same place is built in them on low-priority workers
	 * while the fallback shows; it takes over at the next menu opening (never mid-glide, never under an open menu), with its
	 * still of where the menu is. Render thread.
	 */
	private static LiveEngine upgrade(LiveEngine e, int wPx, int hPx, LiveShots.@Nullable Spot place, long now, boolean opened) {
		if (!Source.GAME.equals(engineKey)) {
			return e;
		}
		Source r = ready;
		if (r == null) {
			// Decided from the scene, not the version: fetched only when this game's own art doesn't cover it (a texture
			// it lacks or has only in the old set, a model built from boxes, the old pre-tinted water).
			List<String> need = e.standIns();
			if (need != null && !need.isEmpty() && !fetchStarted) {
				FlintLog.LOGGER.info("Flint: live background wears {} stand-in(s) here {}; fetching the full textures", need.size(),
					need.size() > 6 ? need.subList(0, 6) + "..." : need);
				startFetch();
			}
			return e;
		}
		LiveEngine n = next;
		if (n == null) {
			try {
				n = create(r, false);
				next = n;
			} catch (RuntimeException | LinkageError ex) {
				FlintLog.LOGGER.warn("Flint: the live background couldn't use the fetched textures", ex);
				ready = null;
				return e;
			}
		}
		if (n.failed()) {
			next = null;
			ready = null;
			n.close();
			return e;
		}
		// Seen like the shown one: its watch counts it away only when no Live menu shows.
		n.seen(now);
		n.size(wPx, hPx);
		if (place != null) {
			n.navigate(place, now);
		}
		LiveEngine.Frame f = n.takeStill();
		if (f != null) {
			nextStill = f;
		}
		LiveEngine.Frame shown = nextStill;
		if (!opened || shown == null || e.moving() || n.moving() || place != null && shown.spot != place) {
			return e;
		}
		engine = n;
		engineKey = r.key;
		next = null;
		nextStill = null;
		motionShown = false;
		landedSince = 0;
		putStill(shown);
		shownRank = LiveStart.ENGINE;
		e.close();
		FlintLog.LOGGER.info("Flint: live background now wears {}", r.key);
		return n;
	}

	/** One background fetch of the pinned textures per start (no retries; offline gives up quietly). */
	private static void startFetch() {
		if (fetchStarted) {
			return;
		}
		// Decided once (the reason is logged once, not each frame), allowed or not.
		fetchStarted = true;
		if (!Source.allowed("flint.live.fetch")) {
			return;
		}
		File dir = Source.cacheDir(configDir);
		Thread t = new Thread(() -> {
			File jar = LiveTextureJar.fetch(dir, LiveTextureJar.web(), id -> Source.allowed("flint.live.installed") ? Source.installed(id) : null);
			Source s = jar == null ? null : Source.open(jar);
			if (s == null) {
				FlintLog.LOGGER.info("Flint: live background textures not fetched (offline or no match); the game's own stay");
				return;
			}
			FlintLog.LOGGER.info("Flint: live background textures fetched: {}", jar);
			ready = s;
		}, "Flint live textures");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		t.start();
	}

	static LiveShots.@Nullable Spot spotOf(@Nullable String place) {
		if (place == null) {
			return null;
		}
		switch (place) {
			case "title":
			case "back":
				return LiveShots.Spot.TITLE;
			case "singleplayer":
				return LiveShots.Spot.SINGLEPLAYER;
			case "multiplayer":
				return LiveShots.Spot.MULTIPLAYER;
			case "settings":
				return LiveShots.Spot.SETTINGS;
			case "store":
				return LiveShots.Spot.STORE;
			case "join":
				return LiveShots.Spot.JOIN;
			default:
				return null;
		}
	}

	// ------------------------------------------------------------------------------------------------------- the textures

	/** Where the block textures come from: the newest game jar on disk, or the running game. */
	static final class Source {
		final LiveTextures.Source reader;
		final String key;

		private Source(LiveTextures.Source reader, String key) {
			this.reader = reader;
			this.key = key;
		}

		/** The key of the running game's own textures (the fallback). */
		static final String GAME = "game";

		/**
		 * The textures to build with now: a jar named for QA, the launcher's installed {@value LiveTextureJar#PINNED}, Flint's
		 * cached copy of it (or of the release that replaced it in the manifest), else the running game's own.
		 */
		static Source find() {
			@Nullable File jar = null;
			String named = System.getProperty("flint.live.textures", "").trim();
			if (!named.isEmpty() && new File(named).isFile()) {
				jar = new File(named);
			}
			if (jar == null && allowed("flint.live.installed")) {
				jar = installed(LiveTextureJar.PINNED);
			}
			if (jar == null) {
				jar = cachedAny(cacheDir(configDir));
			}
			Source s = jar == null ? null : open(jar);
			if (s != null) {
				return s;
			}
			// The running game's own textures.
			ClassLoader loader = LiveBackdrop.class.getClassLoader();
			return new Source(path -> {
				InputStream in = loader.getResourceAsStream(path);
				return in;
			}, GAME);
		}

		/** A client jar's textures (kept open while the scene reads them); null when it isn't one of 1.13 or newer. */
		static @Nullable Source open(File jar) {
			try {
				ZipFile zip = new ZipFile(jar);
				if (zip.getEntry("assets/minecraft/textures/block/stone.png") != null) {
					String id = jar.getName().replaceAll("\\.jar$", "").replaceAll("^client-", "").replaceAll("[^A-Za-z0-9._-]", "");
					return new Source(new ZipReader(zip), id);
				}
				zip.close();
			} catch (IOException e) {
				FlintLog.LOGGER.debug("Flint: couldn't read {}", jar, e);
			}
			return null;
		}

		/** A jar's textures, read while the scene is built; the engine closes it then (an open jar stays locked on Windows). */
		private static final class ZipReader implements LiveTextures.Source, java.io.Closeable {
			private final ZipFile zip;
			private volatile boolean closed;

			ZipReader(ZipFile zip) {
				this.zip = zip;
			}

			@Override
			public InputStream open(String path) throws IOException {
				if (closed) {
					return null;
				}
				ZipEntry entry = zip.getEntry(path);
				return entry == null ? null : zip.getInputStream(entry);
			}

			@Override
			public void close() throws IOException {
				closed = true;
				zip.close();
			}
		}

		/** A QA switch: false only when {@code -D<property>=off}. */
		static boolean allowed(String property) {
			return !"off".equalsIgnoreCase(System.getProperty(property, "").trim());
		}

		/**
		 * Flint's own folder for the texture jar, never Minecraft's or the launcher's: {@code -Dflint.live.cache}, else
		 * "cache/live-textures" in the Flint data folder above the game's folder (one copy for every profile), else the game's
		 * own config folder.
		 */
		static File cacheDir(@Nullable Path config) {
			String named = System.getProperty("flint.live.cache", "").trim();
			if (!named.isEmpty()) {
				return new File(named);
			}
			Path game = config != null ? config.toAbsolutePath() : Path.of("config").toAbsolutePath();
			for (Path p = game; p != null; p = p.getParent()) {
				Path name = p.getFileName();
				if (name != null && name.toString().startsWith("Flint Client")) {
					return p.resolve("cache").resolve("live-textures").toFile();
				}
			}
			return game.resolve("flint").resolve("live-background").resolve("textures").toFile();
		}

		/** Flint's cached jar: the pinned version's, else any other whole one (the release that replaced it). */
		static @Nullable File cachedAny(File dir) {
			File pinned = LiveTextureJar.cached(dir, LiveTextureJar.PINNED);
			if (pinned != null) {
				return pinned;
			}
			File[] all = dir.listFiles((d, n) -> n.startsWith("client-") && n.endsWith(".jar"));
			if (all != null) {
				for (File f : all) {
					File ok = LiveTextureJar.cached(dir, f.getName().substring(7, f.getName().length() - 4));
					if (ok != null) {
						return ok;
					}
				}
			}
			return null;
		}

		/** The launcher's installed jar of version {@code id} ({@code <versions>/<id>/<id>.jar}), or null. */
		static @Nullable File installed(String id) {
			for (File root : versionRoots()) {
				File jar = new File(new File(root, id), id + ".jar");
				if (jar.isFile()) {
					return jar;
				}
			}
			return null;
		}

		/** The launcher's "versions" folders above this game's class and library paths. */
		static List<File> versionRoots() {
			List<File> roots = new ArrayList<>();
			for (String prop : new String[] {"java.library.path", "java.class.path"}) {
				for (String entry : System.getProperty(prop, "").split(File.pathSeparator)) {
					File f = new File(entry);
					for (File p = f; p != null; p = p.getParentFile()) {
						if (p.getName().equals("versions") && !roots.contains(p)) {
							roots.add(p);
							break;
						}
					}
				}
			}
			return roots;
		}
	}
}

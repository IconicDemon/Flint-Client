package com.flintclient.client.backdrop;

import java.io.File;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

/**
 * How Flint Live starts without ever showing an empty title. Three rules, all pure (every line):
 * <ul>
 *   <li>{@link #away}: the menu counts as gone (a first build cancelled, nothing drawn) only when the game keeps drawing frames
 *   without Live, never while the render thread is busy in one long frame (1.8.9's first title frame, a window change, a
 *   screenshot): that cancelled the first build over and over and left the title empty for seconds.</li>
 *   <li>{@link #firstStill}: the picture the first menu frame of a launch shows, read off the render thread while the game
 *   starts: the newest title still kept on disk, any size (it covers the window, cropped, never stretched), this look's before
 *   an older one's. The sharp still of the window's own size follows with a soft cross-fade.</li>
 *   <li>{@link #preview}: with nothing on screen and no still on disk (a first launch), the scene's first picture is drawn
 *   quickly at a lower internal size first, then the supersampled one cross-fades over it.</li>
 * </ul>
 * With nothing at all (a first launch on a slow machine, the scene not built yet) the game's own title panorama shows,
 * turning ({@link com.flintclient.client.backdrop.live.GamePanorama}), and Live fades in over it once its first picture is ready.
 */
final class LiveStart {
	/** No Live menu painted for this long (and frames drawn meanwhile): the menu is gone. */
	static final long AWAY_NS = 1_000_000_000L;
	/** Frames the game must have finished without a Live paint before the menu counts as gone (a stalled frame is one). */
	static final int AWAY_FRAMES = 3;

	/** How sure a still on screen is (a better one replaces it): none, a kept still of another size, the window's own, the engine's. */
	static final int NONE = 0;
	static final int OTHER_SIZE = 1;
	static final int OWN_SIZE = 2;
	static final int ENGINE = 3;

	private LiveStart() {
	}

	/**
	 * Whether the Live menu is gone at {@code now}: it was last painted at {@code seenAt} (0: never) when the game's frame count
	 * was {@code seenFrame}, and it is {@code frames} now (0: this line counts no frames; then the clock alone decides).
	 */
	static boolean away(long now, long seenAt, long frames, long seenFrame) {
		if (seenAt == 0 || now - seenAt <= AWAY_NS) {
			return false;
		}
		return frames == 0 || frames - seenFrame >= AWAY_FRAMES;
	}

	/** A kept still's name: {@code look<L>-<source>[-snow]-<W>x<H>-<spot>.png} (sky covers start with "cover-"). */
	record Kept(int look, String source, boolean snow, int w, int h, String spot) {
	}

	/** {@code name} read as a kept still, or null when it isn't one. */
	static @Nullable Kept parse(String name) {
		if (!name.startsWith("look") || !name.endsWith(".png")) {
			return null;
		}
		String base = name.substring(0, name.length() - 4);
		int dash = base.indexOf('-');
		int last = base.lastIndexOf('-');
		if (dash < 0 || last <= dash) {
			return null;
		}
		int look;
		try {
			look = Integer.parseInt(base.substring(4, dash));
		} catch (NumberFormatException e) {
			return null;
		}
		String spot = base.substring(last + 1);
		String middle = base.substring(dash + 1, last);
		int sizeAt = middle.lastIndexOf('-');
		if (sizeAt <= 0) {
			return null;
		}
		int[] size = LiveRestingStill.size(middle.substring(sizeAt + 1));
		if (size == null) {
			return null;
		}
		String source = middle.substring(0, sizeAt);
		boolean snow = source.endsWith("-snow");
		if (snow) {
			source = source.substring(0, source.length() - 5);
		}
		if (source.isEmpty() || spot.isEmpty()) {
			return null;
		}
		return new Kept(look, source, snow, size[0], size[1], spot);
	}

	/**
	 * The still the first menu frame of a launch shows, before the window's size is known: a title still in {@code dir}, this
	 * {@code look}'s before an older one's, then the same textures ({@code source}) and sky ({@code snow}), then the newest (a
	 * read sets a still's file time, so the newest is the size the player used last). Null when none is kept.
	 */
	static @Nullable File firstStill(Path dir, int look, String source, boolean snow) {
		File[] files = dir.toFile().listFiles((d, n) -> n.startsWith("look") && n.endsWith("-title.png"));
		if (files == null) {
			return null;
		}
		File best = null;
		int bestScore = -1;
		long bestTime = Long.MIN_VALUE;
		for (File f : files) {
			Kept k = parse(f.getName());
			if (k == null || k.look() > look || k.w() < 16 || k.h() < 16) {
				continue;
			}
			int score = (k.look() == look ? 4 : 0) + (k.source().equals(source) ? 2 : 0) + (k.snow() == snow ? 1 : 0);
			long time = f.lastModified();
			if (score > bestScore || score == bestScore && time > bestTime) {
				best = f;
				bestScore = score;
				bestTime = time;
			}
		}
		return best;
	}

	/**
	 * Whether the engine draws a quick picture before the supersampled still: nothing is on screen and the still isn't kept on
	 * disk (a first launch, a size never drawn before with nothing shown).
	 */
	static boolean preview(boolean nothingShown, boolean kept) {
		return nothingShown && !kept;
	}

	/** Whether a still of rank {@code incoming} replaces the one on screen of rank {@code shown}. */
	static boolean replaces(int incoming, int shown) {
		return incoming > shown;
	}

	/** The size a quick picture is drawn at before the window's size is known (16:9; it covers any window). */
	static final int GUESS_W = 1600;
	static final int GUESS_H = 900;
}

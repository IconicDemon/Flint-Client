package com.flintclient.client.backdrop;

/**
 * What a menu shows while Flint Live is the pick. The old menu artwork is never one of them: before Live's first still is
 * ready (the first second of a launch) the theme's flat backdrop shows and Live fades in over it; when Live has turned
 * itself off (a slow machine) its last still shows, or the flat backdrop with none. Pure (every line).
 */
final class LiveShowing {
	/** The picture of a frame. */
	enum Picture {
		/** Live itself: its still or its moving picture. */
		LIVE,
		/** The flat backdrop, then Live over it at the fade's alpha (the first still just became ready). */
		FADE_IN_OVER_FLAT,
		/** Nothing of Live is ready yet: the theme's flat backdrop. */
		FLAT,
		/** Live is off: its last still from disk, still, or the flat backdrop with none. */
		RESTING
	}

	private LiveShowing() {
	}

	/**
	 * The picture for a frame: {@code off} when Live turned itself off or couldn't build, {@code ready} when a still or a
	 * moving picture is in memory, {@code fading} when that picture just took over from the flat backdrop.
	 */
	static Picture of(boolean off, boolean ready, boolean fading) {
		if (off) {
			return Picture.RESTING;
		}
		if (!ready) {
			return Picture.FLAT;
		}
		return fading ? Picture.FADE_IN_OVER_FLAT : Picture.LIVE;
	}
}

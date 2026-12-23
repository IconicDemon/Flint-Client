package com.flintclient.client.backdrop;

/**
 * The size Live builds its stills at. Entering or leaving fullscreen (F11) resizes the window, often several times in a row
 * (a mode switch, the restored size, a GUI scale step): a new size reaches the engine only once it has held for
 * {@link #SETTLE}, so no still is built for a size that is gone a frame later and the cloud deck keeps drifting meanwhile.
 * Until then the picture already shown covers the new size (cropped, never stretched). Pure; render thread.
 */
final class LiveResize {
	/** How long a new window size must hold before Live builds for it. */
	static final long SETTLE = 300_000_000L;

	private int w;
	private int h;
	private int seenW;
	private int seenH;
	private long seenSince;

	/**
	 * The window is {@code winW × winH} now. {@code immediate}: nothing is shown yet (the first menu, after a world), so the
	 * size is taken at once. True when the settled size changed.
	 */
	boolean offer(int winW, int winH, long now, boolean immediate) {
		if (winW == w && winH == h) {
			seenW = 0;
			seenH = 0;
			return false;
		}
		if (immediate || w <= 0 || h <= 0) {
			take(winW, winH);
			return true;
		}
		if (winW != seenW || winH != seenH) {
			seenW = winW;
			seenH = winH;
			seenSince = now;
			return false;
		}
		if (now - seenSince < SETTLE) {
			return false;
		}
		take(winW, winH);
		return true;
	}

	private void take(int winW, int winH) {
		w = winW;
		h = winH;
		seenW = 0;
		seenH = 0;
	}

	/** The settled width (0 before the first offer). */
	int w() {
		return w;
	}

	/** The settled height (0 before the first offer). */
	int h() {
		return h;
	}
}

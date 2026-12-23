package com.flintclient.client.control.rshift;

/**
 * Partnered servers' empty page in words ({@link FlintDiscoverScreen}): a heading and one quiet line, never an error tone for
 * a Store that simply lists nobody yet. Platform-free, so it is tested without a game.
 */
final class DiscoverWords {
	static final String[] NO_MATCH = {"No partner servers match", "Try another name, or clear the search."};
	static final String[] NO_LINK = {"Open Flint to see partner servers",
		"They come from the Flint app. Start Minecraft from Flint to see them."};
	static final String[] OLD_APP = {"Update Flint to see partner servers",
		"This copy of the Flint app doesn't offer them in game yet."};
	static final String[] LOADING = {"Loading partner servers…", "They come from the Flint app."};
	static final String[] OFFLINE = {"Partner servers aren't available right now",
		"Flint can't reach its Store. This page tries again by itself."};
	/** The Store answered with no partners (production on 12-21): a quiet note, never an error or a wait. */
	static final String[] NONE_YET = {"No partner servers yet", "Servers that partner with Flint show here as they join."};

	private DiscoverWords() {
	}

	/**
	 * The heading and line for: a search with no match; no game link (not started from Flint); an app too old for the feed;
	 * still asking; the Store unreachable; or a Store answer with no partners. One of the constants (no allocation per frame).
	 */
	static String[] state(boolean noMatch, boolean linked, boolean absent, boolean known, boolean problem) {
		if (noMatch) {
			return NO_MATCH;
		}
		if (!linked) {
			return NO_LINK;
		}
		if (absent) {
			return OLD_APP;
		}
		if (!known) {
			return LOADING;
		}
		return problem ? OFFLINE : NONE_YET;
	}
}
